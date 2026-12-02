#!/bin/bash
# ============================================================
# stop.sh - Mac/Linux 双系统兼容版本
# 优先按 7001 端口 + JAR 进程名 双向识别，避免 IDE/非标准启动方式漏杀
# ============================================================

JAR_NAME="tdx-quant-1.0-SNAPSHOT.jar"
SERVER_PORT="${SERVER_PORT:-7001}"
SHUTDOWN_TIMEOUT=20

echo "🛑 停止量化系统 [$(date)]"

port_pids() {
    if command -v lsof >/dev/null 2>&1; then
        lsof -tiTCP:"$SERVER_PORT" -sTCP:LISTEN 2>/dev/null || true
    elif command -v fuser >/dev/null 2>&1; then
        fuser -n tcp "$SERVER_PORT" 2>/dev/null | tr ' ' '\n' | grep -E '^[0-9]+$' || true
    elif command -v ss >/dev/null 2>&1; then
        ss -ltnp "sport = :$SERVER_PORT" 2>/dev/null | sed -n 's/.*pid=\([0-9]*\).*/\1/p' || true
    fi
}

jar_pids() {
    pgrep -f "$JAR_NAME" 2>/dev/null || true
}

all_pids() {
    {
        jar_pids
        port_pids
    } | tr ' ' '\n' | grep -E '^[0-9]+$' | sort -u
}

PIDS=$(all_pids | tr '\n' ' ')

if [ -z "$PIDS" ]; then
    echo "⚠️  未找到运行中的 $JAR_NAME 进程，且端口 $SERVER_PORT 未被占用"
    exit 0
fi

echo "🔍 找到进程: $PIDS"
echo "⏳ 优雅关闭应用 (最多${SHUTDOWN_TIMEOUT}秒)..."

for PID in $PIDS; do
    kill -15 "$PID" 2>/dev/null || true
done

for i in $(seq 1 "$SHUTDOWN_TIMEOUT"); do
    REMAINING=$(all_pids | tr '\n' ' ')
    if [ -z "$REMAINING" ]; then
        echo ""
        echo "✅ 应用已成功停止，端口 $SERVER_PORT 已释放"
        exit 0
    fi
    echo -n "."
    sleep 1
done

echo ""
echo "⚠️  优雅关闭超时，强制终止: $(all_pids | tr '\n' ' ')"
for PID in $(all_pids); do
    kill -9 "$PID" 2>/dev/null || true
done
sleep 1

REMAINING=$(all_pids | tr '\n' ' ')
if [ -z "$REMAINING" ]; then
    echo "✅ 应用已强制停止，端口 $SERVER_PORT 已释放"
    exit 0
fi

echo "❌ 应用无法终止! 残留进程: $REMAINING"
echo "❌ 端口 $SERVER_PORT 仍被占用"
exit 1
