package com.tduck.cloud.api.demand;

import com.tduck.cloud.common.exception.BaseException;
import java.util.concurrent.ConcurrentHashMap;
import javax.servlet.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/** 匿名凭证查询与附件下载限速；按登录用户或真实客户端 IP 分桶。 */
@Component
public class DemandRateLimit implements HandlerInterceptor {
  /** 匿名凭证查询每天每桶额度，防止穷举。 */
  private static final int LOOKUP_LIMIT = 30;
  /** 附件下载额度；详情页缩略图预取和重复点击会产生多次请求。 */
  private static final int ATTACHMENT_LIMIT = 120;
  /** AI 简要公示生成额度，防止误循环消耗模型额度。 */
  private static final int BRIEF_LIMIT = 5;

  private final ConcurrentHashMap<String, long[]> windows = new ConcurrentHashMap<>();

  @Override
  public boolean preHandle(HttpServletRequest r, HttpServletResponse response, Object handler) {
    String path = r.getServletPath();
    boolean lookup = path.equals("/demand-api/lookup");
    boolean attachment = path.endsWith("/attachment");
    boolean brief = path.endsWith("/publication/brief");
    if (!lookup && !attachment && !brief) return true;
    long now = System.currentTimeMillis();
    String key = key(r, brief ? "brief" : attachment ? "attachment" : "lookup");
    if (windows.size() > 10000) windows.entrySet().removeIf(e -> now - e.getValue()[0] > 60000);
    long[] window =
        windows.compute(
            key,
            (k, v) ->
                v == null || now - v[0] > 60000
                    ? new long[] {now, 1}
                    : new long[] {v[0], v[1] + 1});
    int limit = brief ? BRIEF_LIMIT : attachment ? ATTACHMENT_LIMIT : LOOKUP_LIMIT;
    if (window[1] > limit)
      throw new BaseException(brief ? "AI 生成过于频繁，请稍后重试" : "查询过于频繁，请稍后重试", 429);
    return true;
  }

  /** 经 Nginx 反代后 remoteAddr 恒为回环地址，优先使用其写入的 X-Real-IP。 */
  private String key(HttpServletRequest r, String scope) {
    Object userId = r.getAttribute("userId");
    if (userId != null) return "user:" + userId + ":" + scope;
    String ip = r.getHeader("X-Real-IP");
    if (ip == null || ip.trim().isEmpty()) ip = r.getRemoteAddr();
    else ip = ip.split(",")[0].trim();
    return "ip:" + ip + ":" + scope;
  }
}
