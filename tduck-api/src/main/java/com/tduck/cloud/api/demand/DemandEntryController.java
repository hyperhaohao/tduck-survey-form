package com.tduck.cloud.api.demand;

import static com.tduck.cloud.api.demand.DemandStore.*;

import com.tduck.cloud.common.util.Result;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Map;
import javax.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** 单据管理员录入与批量导入接口；身份统一取认证拦截器写入的 userId。 */
@RestController
@RequestMapping("/demand-api")
@RequiredArgsConstructor
public class DemandEntryController {
  private final DemandEntry entry;

  @GetMapping("/forms/{key}/entry/schema")
  public Result<?> schema(@PathVariable String key, HttpServletRequest request) {
    return Result.success(entry.schema(key, user(request)));
  }

  @GetMapping("/forms/{key}/entry/users")
  public Result<?> users(
      @PathVariable String key,
      @RequestParam(defaultValue = "") String keyword,
      HttpServletRequest request) {
    return Result.success(entry.users(key, keyword, user(request)));
  }

  @GetMapping("/forms/{key}/entry/template")
  public ResponseEntity<byte[]> template(@PathVariable String key, HttpServletRequest request) {
    DemandEntry.TemplateFile file = entry.template(key, user(request));
    String stamp = new SimpleDateFormat("yyyyMMdd-HHmm").format(new Date());
    String name = "需求录入模板-" + file.formName + "-" + stamp + ".xlsx";
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(
        MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
    headers.setContentDisposition(
        ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build());
    headers.setCacheControl("no-store");
    headers.set("X-Content-Type-Options", "nosniff");
    return new ResponseEntity<>(file.bytes, headers, HttpStatus.OK);
  }

  @PostMapping("/forms/{key}/entry/preview")
  public Result<?> preview(
      @PathVariable String key,
      @RequestBody Map<String, Object> body,
      HttpServletRequest request) {
    return Result.success(entry.preview(key, body, user(request)));
  }

  @PostMapping("/forms/{key}/entry")
  public Result<?> create(
      @PathVariable String key,
      @RequestBody Map<String, Object> body,
      HttpServletRequest request) {
    return Result.success(entry.create(key, body, user(request)));
  }

  private Long user(HttpServletRequest request) {
    return number(request.getAttribute("userId"));
  }
}
