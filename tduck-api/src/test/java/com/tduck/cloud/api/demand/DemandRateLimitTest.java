package com.tduck.cloud.api.demand;

import static org.junit.jupiter.api.Assertions.*;

import com.tduck.cloud.common.exception.BaseException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/** 验证限流按用户/IP 隔离，避免反代后所有用户共用同一额度。 */
class DemandRateLimitTest {

  private MockHttpServletRequest request(String path, Long userId, String realIp) {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
    request.setServletPath(path);
    if (userId != null) request.setAttribute("userId", userId);
    if (realIp != null) request.addHeader("X-Real-IP", realIp);
    request.setRemoteAddr("127.0.0.1");
    return request;
  }

  private void hit(DemandRateLimit limit, MockHttpServletRequest request) {
    limit.preHandle(request, new org.springframework.mock.web.MockHttpServletResponse(), null);
  }

  @Test
  void usersDoNotShareQuota() {
    DemandRateLimit limit = new DemandRateLimit();
    for (int i = 0; i < 120; i++) hit(limit, request("/demand-api/requests/1/attachment", 10L, null));
    hit(limit, request("/demand-api/requests/1/attachment", 20L, null));
    hit(limit, request("/demand-api/requests/1/attachment", 30L, null));
  }

  @Test
  void attachmentLimitRejectsFurtherRequestsPerUser() {
    DemandRateLimit limit = new DemandRateLimit();
    for (int i = 0; i < 120; i++) hit(limit, request("/demand-api/requests/1/attachment", 10L, null));
    BaseException error =
        assertThrows(
            BaseException.class,
            () -> hit(limit, request("/demand-api/requests/1/attachment", 10L, null)));
    assertEquals(429, error.getCode());
  }

  @Test
  void anonymousClientsUseRealIpBehindProxy() {
    DemandRateLimit limit = new DemandRateLimit();
    for (int i = 0; i < 30; i++) hit(limit, request("/demand-api/lookup", null, "192.168.1.8"));
    hit(limit, request("/demand-api/lookup", null, "192.168.1.9"));
    BaseException error =
        assertThrows(
            BaseException.class,
            () -> hit(limit, request("/demand-api/lookup", null, "192.168.1.8")));
    assertEquals(429, error.getCode());
  }
}
