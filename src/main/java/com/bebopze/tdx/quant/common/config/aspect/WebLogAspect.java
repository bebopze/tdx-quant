package com.bebopze.tdx.quant.common.config.aspect;

import com.alibaba.fastjson2.JSON;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.stream.Collectors;

import static com.bebopze.tdx.quant.common.util.DateTimeUtil.formatNow2Hms;


/**
 * web层 - 统一拦截
 *
 * @author bebopze
 * @date 2025/5/11
 */
@Slf4j
@Aspect
@Component
public class WebLogAspect {


    /**
     * 捕获 com.bebopze.tdx.quant 下所有 Controller 类的方法       ->       ( @RestController   ||   @Controller )   &&   com.bebopze.tdx.quant
     */
    @Around("(within(@org.springframework.web.bind.annotation.RestController *) "
            + "|| within(@org.springframework.stereotype.Controller *)) "
            + "&& execution(* com.bebopze.tdx.quant..*(..))")
    public Object doBefore(ProceedingJoinPoint pjp) throws Throwable {
        long startTime = System.currentTimeMillis();


        // 日志记录
        log(pjp.getArgs());


        try {
            // exec
            return pjp.proceed();
        } finally {
            // 统计时间（异常请求也必须记录耗时）
            log.info("{}   -   totalTime : {}", requestPath(), formatNow2Hms(startTime));
        }
    }


    /**
     * 记录日志
     *
     * @param args
     */
    private void log(Object[] args) {

        HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();

        List<Object> argList = Arrays.stream(args)
                                     .filter(arg -> !(arg instanceof HttpServletRequest) && !(arg instanceof HttpServletResponse))
                                     .collect(Collectors.toList());


        if (CollectionUtils.isEmpty(argList)) {
            log.info(String.join(" ", Arrays.asList(request.getServletPath(), getIpAddress(request))));
        } else {
            log.info(String.join(" ", Arrays.asList(request.getServletPath(), getIpAddress(request), requestParam(request, argList))));
        }
    }


    private String requestParam(HttpServletRequest request, List<Object> argList) {

        Enumeration<String> parameterNames = request.getParameterNames();
        StringBuilder params = new StringBuilder();

        while (parameterNames.hasMoreElements()) {
            String paramName = parameterNames.nextElement();
            String paramValue = request.getParameter(paramName);
            params.append(paramName).append("=").append(paramValue).append("&");
        }

        return params.isEmpty() ? JSON.toJSONString(argList.size() > 1 ? argList : argList.getFirst()) : params.substring(0, params.length() - 1);
    }


    private String requestPath() {
        HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
        return request.getServletPath();
    }


    /**
     * 获取请求主机IP地址,如果通过代理进来，则透过防火墙获取真实IP地址;
     *
     * @param request
     * @return
     * @throws IOException
     */
    public final static String getIpAddress(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");

        if (ip == null || ip.length() == 0 || "unknown".equalsIgnoreCase(ip)) {
            if (ip == null || ip.length() == 0 || "unknown".equalsIgnoreCase(ip)) {
                ip = request.getHeader("Proxy-Client-IP");
            }
            if (ip == null || ip.length() == 0 || "unknown".equalsIgnoreCase(ip)) {
                ip = request.getHeader("WL-Proxy-Client-IP");
            }
            if (ip == null || ip.length() == 0 || "unknown".equalsIgnoreCase(ip)) {
                ip = request.getHeader("HTTP_CLIENT_IP");
            }
            if (ip == null || ip.length() == 0 || "unknown".equalsIgnoreCase(ip)) {
                ip = request.getHeader("HTTP_X_FORWARDED_FOR");
            }
            if (ip == null || ip.length() == 0 || "unknown".equalsIgnoreCase(ip)) {
                ip = request.getRemoteAddr();
            }
        } else if (ip.length() > 15) {
            String[] ips = ip.split(",");
            for (String strIp : ips) {
                if (!("unknown".equalsIgnoreCase(strIp))) {
                    ip = strIp;
                    break;
                }
            }
        }
        return ip;
    }


}