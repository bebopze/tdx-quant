#!/bin/bash
# ============================================================
# start.sh - Mac/Linux 双系统兼容版本（JAR 查找优先：同目录 -> target -> 默认 IDEA 模式）
# 强制 JVM 使用 UTF-8，导出 LANG/LC_ALL（解决远端日志乱码）
# 用于启动 TdxQuant 量化系统
# ============================================================

# ==================== 配置 ====================
JAR_NAME="tdx-quant-1.0-SNAPSHOT.jar"
SERVER_PORT=7001
PROFILE="prod"
STARTUP_TIMEOUT=150
# ==============================================

# 获取脚本所在目录
SCRIPT_DIR=$(cd "$(dirname "$0")" && pwd)

# 尝试推断可能的项目根（IDEA 下为 SCRIPT_DIR/../..）
POSSIBLE_APP_HOME=$(cd "$SCRIPT_DIR/../.." 2>/dev/null && pwd || echo "")

echo "🔍 开始查找 JAR: $JAR_NAME"
echo "📁 脚本所在目录: $SCRIPT_DIR"
echo "📁 推测的项目根 (possible): ${POSSIBLE_APP_HOME:-<none>}"

# 1) 优先：脚本同目录
echo "1) 检查脚本同目录: $SCRIPT_DIR/$JAR_NAME"
if [ -f "$SCRIPT_DIR/$JAR_NAME" ]; then
    MODE_HINT="deployed-remote"
    APP_HOME="$SCRIPT_DIR"
    JAR_FILE="$SCRIPT_DIR/$JAR_NAME"
    echo "   -> 找到：使用脚本同目录的 JAR（模式: ${MODE_HINT}）"
else
    echo "   -> 未找到同目录 JAR"
    # 2) 其次：IDEA target
    if [ -n "$POSSIBLE_APP_HOME" ]; then
        echo "2) 检查 IDEA target: $POSSIBLE_APP_HOME/target/$JAR_NAME"
        if [ -f "$POSSIBLE_APP_HOME/target/$JAR_NAME" ]; then
            MODE_HINT="local-IDEA"
            APP_HOME="$POSSIBLE_APP_HOME"
            JAR_FILE="$APP_HOME/target/$JAR_NAME"
            echo "   -> 找到：使用 IDEA target 下的 JAR（模式: ${MODE_HINT}）"
        else
            echo "   -> 未在 target 中找到 JAR"
            MODE_HINT="local-IDEA-default"
            APP_HOME="$POSSIBLE_APP_HOME"
            JAR_FILE="$APP_HOME/target/$JAR_NAME"
            echo "   -> 未找到任何 JAR，缺省回到 IDEA 模式（将尝试路径: $JAR_FILE）"
        fi
    else
        MODE_HINT="local-IDEA-default"
        APP_HOME="$SCRIPT_DIR/../.."
        JAR_FILE="$APP_HOME/target/$JAR_NAME"
        echo "2) 无法推断 IDEA 项目根，缺省回到 IDEA 模式（将尝试路径: $JAR_FILE）"
    fi
fi



PID_FILE="$APP_HOME/logs/app.pid"
STARTUP_LOG="$APP_HOME/logs/startup.log"
LOG_DIR="$APP_HOME/logs"
GC_LOG_DIR="$APP_HOME/logs/gc"

echo "🔎 最终决定 -> 模式: $MODE_HINT"
echo "   APP_HOME = $APP_HOME"
echo "   JAR_FILE = $JAR_FILE"
echo "   LOG_DIR = $LOG_DIR"
echo "   GC_LOG_DIR = $GC_LOG_DIR"



# 验证 JAR 文件存在
if [ ! -f "$JAR_FILE" ]; then
    echo "❌ JAR文件不存在: $JAR_FILE"
    echo "💡 本地执行请先：mvn clean package -DskipTests（或确认 target/$JAR_NAME 存在）"
    echo "💡 部署执行请确认 deploy.sh 已把 $JAR_NAME 上传到脚本同目录（$SCRIPT_DIR）"
    exit 1
fi



# 创建日志目录
mkdir -p "$LOG_DIR" "$GC_LOG_DIR"
echo "📝   创建日志目录 $LOG_DIR   $GC_LOG_DIR"



# --- 强制设置环境 locale（防止 ssh 非交互 shell 无 locale，引发日志编码问题） ---
# 优先使用已有的 LANG，否则使用 zh_CN.UTF-8（可改为 en_US.UTF-8）
export LANG="${LANG:-zh_CN.UTF-8}"
export LC_ALL="${LC_ALL:-$LANG}"
echo "🗺️  当前环境 LANG=$LANG LC_ALL=$LC_ALL"



# 智能内存配置 - Mac/Linux 兼容
if [[ "$OSTYPE" == "darwin"* ]]; then
    # Mac系统
    TOTAL_MEM=$(sysctl -n hw.memsize 2>/dev/null | awk '{printf "%.0f", $1/1024/1024/1024}')
    IS_MAC=true
else
    # Linux系统
    TOTAL_MEM=$(free -g 2>/dev/null | awk '/^Mem:/{print $2}')
    IS_MAC=false
fi

if ! [[ "$TOTAL_MEM" =~ ^[0-9]+$ ]] || [ -z "$TOTAL_MEM" ] || [ "$TOTAL_MEM" -lt 1 ]; then
    TOTAL_MEM=4
fi


echo "🖥️  系统类型: $([ "$IS_MAC" = true ] && echo "Mac" || echo "Linux")"
echo "📊 总内存: ${TOTAL_MEM}GB"


# 基础内存计算 (65% 总内存)
MAX_HEAP=$(( TOTAL_MEM * 65/100 ))


# 应用边界限制
if [ "$MAX_HEAP" -gt 50 ]; then MAX_HEAP=50; fi
if [ "$MAX_HEAP" -lt 16 ]; then MAX_HEAP=16; fi
if [ "$MAX_HEAP" -lt 1 ]; then MAX_HEAP=1; fi

# ========== 根据堆大小计算 G1 Region Size ==========
if [ "$MAX_HEAP" -ge 32 ]; then
    G1_REGION_SIZE="32m"
elif [ "$MAX_HEAP" -ge 16 ]; then
    G1_REGION_SIZE="16m"
elif [ "$MAX_HEAP" -ge 8 ]; then
    G1_REGION_SIZE="8m"
else
    G1_REGION_SIZE="4m"
fi


# Mac系统特殊处理：增加20%内存分配
if [ "$IS_MAC" = true ]; then
    # 使用bc进行浮点数计算，然后取整
    MAC_HEAP=$(echo "scale=0; $MAX_HEAP * 0.65 / 1" | bc)

    # 重新应用边界限制 (Mac处理后可能超过50GB)
    if [ "$MAC_HEAP" -gt 50 ]; then
        MAC_HEAP=50
        echo "⚠️  Mac内存调整后超过50GB，限制为50GB"
    fi

    echo "🍎 Mac系统特殊处理: 基础内存 ${MAX_HEAP}GB * 0.65 = ${MAC_HEAP}GB"
    MAX_HEAP=$MAC_HEAP
fi


echo "✅ 最终MAX_HEAP配置: ${MAX_HEAP}GB"



# 计算软上限（78% 的 Xmx，向下取整，最小 1g）
SOFT_MAX_HEAP=$(( MAX_HEAP * 78 / 100 ))
[ "$SOFT_MAX_HEAP" -lt 1 ] && SOFT_MAX_HEAP=1

echo "✅ SoftMaxHeapSize: ${SOFT_MAX_HEAP}GB"



# 验证计算结果
echo "----------------------------------------"
echo "内存计算详情:"
echo "  系统总内存: ${TOTAL_MEM}GB"
echo "  65% 基础值: $(( TOTAL_MEM * 65 / 100 ))GB"
echo "  Mac调整: $([ "$IS_MAC" = true ] && echo "✅ 启用 (×0.65)" || echo "❌ 未启用")"
echo "  边界限制: 1GB ≤ HEAP ≤ 50GB"
echo "  最终分配: ${MAX_HEAP}GB"
echo "  G1 Region: ${G1_REGION_SIZE}"
echo "----------------------------------------"



echo "🖥️  启动量化系统 [$(date)]"
echo "📊 物理内存: ${TOTAL_MEM}GB | 分配堆内存: ${MAX_HEAP}GB"
echo "🚀 JAR文件: $JAR_FILE"
echo "🔗 访问地址: http://localhost:$SERVER_PORT"



# 检查是否已在运行：JAR 进程名 + 端口占用双保险
EXISTING_PID=$(pgrep -f "$JAR_NAME" 2>/dev/null | head -1 || true)
if [ -z "$EXISTING_PID" ] && command -v lsof >/dev/null 2>&1; then
    EXISTING_PID=$(lsof -tiTCP:"$SERVER_PORT" -sTCP:LISTEN 2>/dev/null | head -1 || true)
fi
if [ -n "$EXISTING_PID" ]; then
    echo "⚠️  应用已在运行中 (PID: $EXISTING_PID)"
    echo "💡 如需重启，请先执行: ./stop.sh"
    exit 1
fi



# 切换到 APP_HOME
cd "$APP_HOME" || {
    echo "❌ 无法切换到目录: $APP_HOME"
    exit 1
}



# 清空或创建启动日志
: > "$STARTUP_LOG"



# JVM 参数
JAVA_OPTS=(
    # ========== 堆内存配置 ==========
    -Xms1g
    -Xmx${MAX_HEAP}g
    -XX:MaxDirectMemorySize=4g
    -XX:+AlwaysPreTouch

    # ========== ZGC 配置 ==========
    -XX:+UseZGC
    -XX:SoftMaxHeapSize=${SOFT_MAX_HEAP}g
    -XX:ConcGCThreads=4
    -XX:+UseStringDeduplication
    # -XX:+UseCompressedOops

    # ========== OOM 处理 ==========
    -XX:+HeapDumpOnOutOfMemoryError
    -XX:HeapDumpPath=$GC_LOG_DIR/heapdump-%t.hprof
    -XX:+ExitOnOutOfMemoryError
    -XX:ErrorFile=$GC_LOG_DIR/hs_err_pid%p.log

    # ========== 性能分析 ==========
    -XX:+UnlockDiagnosticVMOptions
    -XX:+DebugNonSafepoints

    # ========== Java 25 兼容 ==========
    --enable-native-access=ALL-UNNAMED
    --add-opens=java.base/java.lang=ALL-UNNAMED
    --add-opens=java.base/java.nio=ALL-UNNAMED
    --add-opens=java.base/sun.nio.ch=ALL-UNNAMED

    # ========== Spring Boot 优化 ==========
    -Dspring.jmx.enabled=false
    -Dspring.main.lazy-initialization=false
    -Djava.security.egd=file:/dev/./urandom

    # ========== 编码配置 ==========
    -Dfile.encoding=UTF-8
    -Dsun.stdout.encoding=UTF-8
    -Dsun.stderr.encoding=UTF-8
    -Duser.timezone=Asia/Shanghai
    -Duser.language=zh
    -Duser.region=CN
)

# GC 日志（生产环境建议开启）
GC_LOG_OPTS=(
    # ========== GC 日志配置 ==========
    -Xlog:gc*:file=$GC_LOG_DIR/gc-%t.log:time,uptime,level,tags:filecount=10,filesize=100M
    -Xlog:safepoint:file=$GC_LOG_DIR/safepoint-%t.log:time,uptime:filecount=5,filesize=50M

    # ========== JFR 持续录制（生产环境推荐）==========
    -XX:StartFlightRecording=disk=true,maxsize=1G,maxage=6h,dumponexit=true,dumponexitpath=$GC_LOG_DIR/jfr-exit-%t.jfr,filename=$GC_LOG_DIR/continuous-recording.jfr,settings=default
)

# 启动
# 注意：仅使用 nohup + & 在某些终端（尤其是 macOS Terminal）关闭窗口时，
# 进程仍可能随控制终端/进程组收到 SIGHUP/SIGTERM。
# 这里优先使用 setsid 创建新会话；macOS 没有 setsid 时用 Python os.setsid()。
if command -v setsid >/dev/null 2>&1; then
    nohup setsid java "${JAVA_OPTS[@]}" "${GC_LOG_OPTS[@]}" \
        -jar "$JAR_FILE" \
        --spring.profiles.active="$PROFILE" \
        --server.port="$SERVER_PORT" \
        </dev/null >> "$STARTUP_LOG" 2>&1 &
else
    nohup python3 -c '
import os, sys
log = os.open(sys.argv[1], os.O_WRONLY | os.O_CREAT | os.O_APPEND, 0o644)
nul = os.open(os.devnull, os.O_RDONLY)
os.dup2(nul, 0)
os.dup2(log, 1)
os.dup2(log, 2)
os.setsid()
os.execvp(sys.argv[2], sys.argv[2:])
' "$STARTUP_LOG" java "${JAVA_OPTS[@]}" "${GC_LOG_OPTS[@]}" \
        -jar "$JAR_FILE" \
        --spring.profiles.active="$PROFILE" \
        --server.port="$SERVER_PORT" \
        </dev/null >> "$STARTUP_LOG" 2>&1 &
fi

JAVA_PID=$!
disown $JAVA_PID 2>/dev/null || true



echo "⏳ 启动中 (PID: $JAVA_PID)，等待服务就绪..."

port_owner_pids() {
    if command -v lsof >/dev/null 2>&1; then
        lsof -tiTCP:"$SERVER_PORT" -sTCP:LISTEN 2>/dev/null || true
    elif command -v ss >/dev/null 2>&1; then
        ss -ltnp "sport = :$SERVER_PORT" 2>/dev/null | sed -n 's/.*pid=\([0-9]*\).*/\1/p' || true
    fi
}

for i in $(seq 1 $STARTUP_TIMEOUT); do
    if nc -z localhost $SERVER_PORT 2>/dev/null; then
        PORT_PIDS=$(port_owner_pids | tr '\n' ' ')
        if [ -n "$PORT_PIDS" ] && ! echo " $PORT_PIDS " | grep -qw "$JAVA_PID"; then
            echo ""
            echo "❌ 端口 $SERVER_PORT 被其他进程占用: $PORT_PIDS"
            echo "❌ 新进程 $JAVA_PID 启动失败（未占用该端口），终止新进程"
            kill -9 "$JAVA_PID" 2>/dev/null || true
            echo "📄 启动日志: $STARTUP_LOG"
            exit 1
        fi
        if ! kill -0 "$JAVA_PID" 2>/dev/null; then
            echo ""
            echo "❌ 端口已开放，但新进程 $JAVA_PID 已退出，疑似启动失败"
            echo "📄 启动日志: $STARTUP_LOG"
            tail -50 "$STARTUP_LOG"
            exit 1
        fi
        echo ""
        echo "✅ 应用启动成功 (PID: ${JAVA_PID}，端口 $SERVER_PORT 已由该进程监听)"
        echo "📄 启动日志: $STARTUP_LOG"
        echo "$JAVA_PID" > "$PID_FILE"
        exit 0
    fi

    if ! kill -0 $JAVA_PID 2>/dev/null; then
        echo ""
        echo "❌ 应用启动失败（进程已退出）"
        echo "📄 最近错误日志:"
        echo "─────────────────────────────────"
        tail -50 "$STARTUP_LOG"
        echo "─────────────────────────────────"
        exit 1
    fi

    if [ $((i % 10)) -eq 0 ]; then
        echo ""
        echo "⏳ 已等待 ${i}s..."
    else
        echo -n "."
    fi
    sleep 1
done

echo ""
echo "⚠️  启动超时（${STARTUP_TIMEOUT}秒）"
echo "📄 请检查日志: $STARTUP_LOG"
tail -50 "$STARTUP_LOG"
exit 1







##!/bin/bash
## start.sh
#
#JAVA_OPTS=(
#    -Xms8g
#    -Xmx36g
#    -XX:+UseG1GC
#    -XX:MaxGCPauseMillis=200
#    -XX:+AlwaysPreTouch
#    -XX:InitiatingHeapOccupancyPercent=30
#    -XX:G1ReservePercent=10
#    -XX:MaxDirectMemorySize=4g
#)
#
#java "${JAVA_OPTS[@]}" -jar target/tdx-quant-1.0-SNAPSHOT.jar \
#    --spring.profiles.active=prod \
#    --server.port=7001