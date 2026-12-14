package com.tduck.cloud.api.demand;

import cn.hutool.json.JSONUtil;
import com.tduck.cloud.common.exception.BaseException;
import com.tduck.cloud.form.vo.FormFieldVO;
import java.util.*;
import org.springframework.stereotype.Service;

/** 按收集单配置「需求总表 / 待我处理」显示的列；系统列固定，表单字段列来自当前表单题目。 */
@Service
public class DemandColumnConfig {
  static final int MAX_LABEL_LENGTH = 20;

  /** 固定系统列，key 与列表行字段一致。 */
  static final List<String[]> SYSTEM_COLUMNS =
      Collections.unmodifiableList(
          Arrays.asList(
              new String[] {"title", "需求"},
              new String[] {"submitterName", "填报者"},
              new String[] {"department", "填报人部门"},
              new String[] {"handlerName", "经办人"},
              new String[] {"dueAt", "处理时限"},
              new String[] {"decision", "采纳结果"},
              new String[] {"progress", "实施进度"},
              new String[] {"createTime", "提报时间"},
              new String[] {"replyTime", "回复时间"},
              new String[] {"requestNo", "需求编号"}));

  /**
   * 默认显示列：需求、填报者、经办人、采纳结果、实施进度、提报时间、回复时间。 需求编号、部门默认隐藏。
   */
  static final List<String> DEFAULT_KEYS =
      Collections.unmodifiableList(
          Arrays.asList(
              "title",
              "submitterName",
              "handlerName",
              "decision",
              "progress",
              "createTime",
              "replyTime"));

  private final DemandFormFields formFields;

  public DemandColumnConfig(DemandFormFields formFields) {
    this.formFields = formFields;
  }

  /**
   * 解析库中 JSON；兼容旧版 key 数组与新版 {columns, labels} 对象，为空或非法时返回默认列。
   * 每项返回 key、label（自定义或默认）、defaultLabel、type、sort；title 始终固定首列。
   */
  public List<Map<String, Object>> resolve(
      String formKey, Object stored, List<FormFieldVO> fields) {
    Map<String, String> allowed = allowedKeys(fields);
    RawConfig raw = readConfig(stored);
    List<String> keys = filterKeys(raw.keys, allowed);
    if (keys.isEmpty()) keys = new ArrayList<>(DEFAULT_KEYS);
    ensureTitleFirst(keys);
    List<Map<String, Object>> result = new ArrayList<>();
    for (String key : keys) {
      String defaultLabel = allowed.get(key);
      String custom = cleanLabel(raw.labels.get(key));
      if (codePointLength(custom) > MAX_LABEL_LENGTH) custom = "";
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("key", key);
      item.put("label", custom.isEmpty() ? defaultLabel : custom);
      item.put("defaultLabel", defaultLabel);
      item.put("type", isSystem(key) ? "SYSTEM" : "FIELD");
      item.put("sort", result.size());
      result.add(item);
    }
    return result;
  }

  /** 当前配置中可见的表单字段列 key，按配置顺序。 */
  public List<String> visibleFormKeys(List<Map<String, Object>> columns) {
    List<String> keys = new ArrayList<>();
    if (columns == null) return keys;
    for (Map<String, Object> column : columns) {
      String key = String.valueOf(column.get("key"));
      if (!isSystem(key)) keys.add(key);
    }
    return keys;
  }

  /** 校验并规范化前端提交的列配置（支持旧 key 数组或 {columns, labels} 对象）。 */
  public String normalize(Object body, List<FormFieldVO> fields) {
    RawConfig raw;
    if (body instanceof Map
        || (body instanceof String && ((String) body).trim().startsWith("{"))) {
      raw = readConfig(body);
    } else {
      raw = new RawConfig();
      readKeysInto(body, raw.keys);
    }
    return normalizeConfig(raw, fields);
  }

  /** 校验并规范化显式传入的列顺序与自定义名称映射。 */
  public String normalize(Object columns, Object labels, List<FormFieldVO> fields) {
    RawConfig raw = new RawConfig();
    readKeysInto(columns, raw.keys);
    readLabelsInto(labels, raw.labels);
    return normalizeConfig(raw, fields);
  }

  /** 系统列 key 集合。 */
  public static boolean isSystem(String key) {
    for (String[] column : SYSTEM_COLUMNS) if (column[0].equals(key)) return true;
    return false;
  }

  private String normalizeConfig(RawConfig raw, List<FormFieldVO> fields) {
    Map<String, String> allowed = allowedKeys(fields);
    List<String> keys = filterKeys(raw.keys, allowed);
    if (keys.isEmpty()) keys = new ArrayList<>(DEFAULT_KEYS);
    ensureTitleFirst(keys);
    Map<String, String> labels = new LinkedHashMap<>();
    for (String key : keys) {
      String cleaned = cleanLabel(raw.labels.get(key));
      if (cleaned.isEmpty()) continue;
      if (codePointLength(cleaned) > MAX_LABEL_LENGTH) {
        throw new BaseException("显示名称不能超过20个字");
      }
      if (cleaned.equals(allowed.get(key))) continue;
      labels.put(key, cleaned);
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("columns", keys);
    out.put("labels", labels);
    return JSONUtil.toJsonStr(out);
  }

  /** 允许选择的列：系统列 + 当前表单题目（排除部门题）。 */
  private Map<String, String> allowedKeys(List<FormFieldVO> fields) {
    Map<String, String> allowed = new LinkedHashMap<>();
    for (String[] column : SYSTEM_COLUMNS) allowed.put(column[0], column[1]);
    if (fields != null) {
      for (FormFieldVO field : fields) {
        if (formFields.isDepartmentField(field)) continue;
        String key = String.valueOf(field.getValue());
        if (key.isEmpty() || "null".equals(key)) continue;
        allowed.putIfAbsent(key, String.valueOf(field.getLabel()));
      }
    }
    return allowed;
  }

  private List<String> filterKeys(List<String> rawKeys, Map<String, String> allowed) {
    List<String> keys = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    for (String raw : rawKeys) {
      String key = raw == null ? "" : raw.trim();
      if (key.isEmpty() || !allowed.containsKey(key) || !seen.add(key)) continue;
      keys.add(key);
    }
    return keys;
  }

  private void ensureTitleFirst(List<String> keys) {
    keys.remove("title");
    keys.add(0, "title");
  }

  private String cleanLabel(String value) {
    if (value == null) return "";
    return value.replaceAll("[\\s\\u3000]+", " ").trim();
  }

  private int codePointLength(String value) {
    return value.codePointCount(0, value.length());
  }

  private RawConfig readConfig(Object source) {
    RawConfig raw = new RawConfig();
    if (source == null) return raw;
    if (source instanceof Map) {
      Map<?, ?> map = (Map<?, ?>) source;
      if (map.containsKey("columns")) {
        readKeysInto(map.get("columns"), raw.keys);
        readLabelsInto(map.get("labels"), raw.labels);
      }
      return raw;
    }
    if (source instanceof String) {
      String text = String.valueOf(source).trim();
      if (text.isEmpty()) return raw;
      try {
        if (text.startsWith("[")) {
          readKeysInto(JSONUtil.parseArray(text), raw.keys);
        } else if (text.startsWith("{")) {
          return readConfig(JSONUtil.parseObj(text));
        }
      } catch (Exception ignored) {
        raw.keys.clear();
        raw.labels.clear();
      }
      return raw;
    }
    if (source instanceof Iterable) readKeysInto(source, raw.keys);
    return raw;
  }

  private void readKeysInto(Object source, List<String> keys) {
    if (source == null) return;
    if (source instanceof String) {
      String text = ((String) source).trim();
      if (!text.startsWith("[")) return;
      try {
        readKeysInto(JSONUtil.parseArray(text), keys);
      } catch (Exception ignored) {
        // 非法 JSON 按无选择处理。
      }
      return;
    }
    if (source instanceof Iterable) {
      for (Object item : (Iterable<?>) source) {
        if (item == null) continue;
        String key = String.valueOf(item).trim();
        if (!key.isEmpty()) keys.add(key);
      }
    }
  }

  private void readLabelsInto(Object source, Map<String, String> labels) {
    if (source == null) return;
    if (source instanceof String) {
      String text = ((String) source).trim();
      if (!text.startsWith("{")) return;
      try {
        readLabelsInto(JSONUtil.parseObj(text), labels);
      } catch (Exception ignored) {
        // 非法 JSON 忽略自定义名称。
      }
      return;
    }
    if (source instanceof Map) {
      for (Map.Entry<?, ?> entry : ((Map<?, ?>) source).entrySet()) {
        if (entry.getKey() == null || entry.getValue() == null) continue;
        String key = String.valueOf(entry.getKey()).trim();
        if (!key.isEmpty()) labels.put(key, String.valueOf(entry.getValue()));
      }
    }
  }

  private static final class RawConfig {
    private final List<String> keys = new ArrayList<>();
    private final Map<String, String> labels = new LinkedHashMap<>();
  }
}
