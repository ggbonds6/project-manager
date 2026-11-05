package com.pmgt.ai.module.admin;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * {@code /admin/**} 的入站鉴权（MS2，<b>上线双副本前必须配</b>）。
 *
 * <p>为什么现在必须有：AI 服务此前<b>没有任何入站鉴权</b>（grep 只有检索类的内部拦截，
 * 不是 Web 鉴权）。单实例时靠网络隔离还能接受；一旦双副本，{@code /admin/reindex}
 * 在内网可被任何人 curl —— 跨实例锁也就形同虚设（谁都能发重建命令）。
 *
 * <p>为什么空 token 时不校验：保持"没配就还是老行为"，避免升级即断服。
 * 但它在部署清单里被标成**必须项**——空着上双副本 = 自己拆掉锁。
 *
 * <p>比较用常量时间：{@code MessageDigest.isEqual} 而不是 {@code equals}，
 * 避免按字节提前返回泄漏 token 前缀。
 */
@Component
public class AdminTokenFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(AdminTokenFilter.class);

    private final String token;

    public AdminTokenFilter(@Value("${AI_TOKEN:}") String token) {
        this.token = token == null ? "" : token.trim();
        if (this.token.isEmpty()) {
            log.warn("AI_TOKEN 未配置：/admin/** 不做鉴权（仅适用于单实例内网环境；"
                    + "上线双副本前必须配置，并与主系统 AI_SERVICE_TOKEN 一致）");
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI();
        boolean adminPath = path != null && (path.equals("/admin") || path.startsWith("/admin/"));
        if (!adminPath || token.isEmpty()) {
            chain.doFilter(request, response);
            return;
        }
        String header = request.getHeader("Authorization");
        String presented = header != null && header.startsWith("Bearer ")
                ? header.substring("Bearer ".length()).trim()
                : "";
        if (!presented.isEmpty() && MessageDigest.isEqual(
                presented.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8))) {
            chain.doFilter(request, response);
            return;
        }
        // 文案点明"缺少/不匹配服务间令牌"，避免被误判成"接口不存在"或"服务挂了"
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"detail\":\"/admin 接口需要服务间令牌（Authorization: Bearer <AI_TOKEN>），"
                + "当前请求缺少或令牌不匹配\"}");
    }
}
