package com.tduck.cloud.api.demand;

import cn.hutool.json.JSONUtil;
import com.tduck.cloud.form.vo.FormFieldVO;
import java.util.*;
import org.springframework.stereotype.Service;

/** 按收集单配置「需求总表 / 待我处理」显示的列；系统列固定，表单字段列来自当前表单题目。 */
@Service
public class DemandColumnConfig {
  /** 固定系统列，key 与列表行字段一致。 */
  static final List<String[]> SYSTEM_COLUMNS =
      Collections.unmodifiableList(
          Arrays.asList(
              new String[] {"title", "需求"},
              new String[] {"submitterName", "填报者"},
              new String[] {"department", "填报人部门"},
              new String[] {"handlerName", "经办人"},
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

  /** 解析库中 JSON；为空返回默认列。 */
  public List<Map<String, Object>> resolve(
      String formKey, Object stored, List<FormFieldVO> fields) {
    Map<String, String> allowed = allowedKeys(fields);
    Map<String, Object> defaults = defaults();
    List<Map<String, Object>> result = new ArrayList<>();
    if (stored == null || String.valueOf(stored).trim().isEmpty()) {
      for (String key : DEFAULT_KEYS) {
        Map<String, Object> item = new LinkedHashMap<>((Map<String, Object>) defaults.get(key));
        item.put("sort", result.size());
        result.add(item);
      }
      return result;
    }
    List<String> rawKeys;
    try {
      rawKeys = JSONUtil.toList(String.valueOf(stored), String.class);
    } catch (Exception ignored) {
      rawKeys = new ArrayList<>();
    }
    Set<String> seen = new LinkedHashSet<>();
    for (String key : rawKeys) {
      if (key == null || !allowed.containsKey(key) || seen.contains(key)) continue;
      seen.add(key);
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("key", key);
      item.put("label", allowed.get(key));
      item.put("type", isSystem(key) ? "SYSTEM" : "FIELD");
      item.put("sort", result.size());
      result.add(item);
    }
    if (result.isEmpty()) return resolve(formKey, null, fields);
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

  /** 校验并规范化前端提交的列顺序，丢弃非法键并按现有字段重排。 */
  public String normalize(Object body, List<FormFieldVO> fields) {
    Map<String, String> allowed = allowedKeys(fields);
    List<String> keys = new ArrayList<>();
    if (body instanceof Collection) {
      for (Object item : (Collection<?>) body) {
        String key = item == null ? "" : String.valueOf(item).trim();
        if (!key.isEmpty() && allowed.containsKey(key) && !keys.contains(key)) keys.add(key);
      }
    } else if (body instanceof String) {
      try {
        for (Object item : JSONUtil.toList((String) body, String.class)) {
          String key = item == null ? "" : String.valueOf(item).trim();
          if (!key.isEmpty() && allowed.containsKey(key) && !keys.contains(key)) keys.add(key);
        }
      } catch (Exception ignored) {
        // 非法 JSON 按无选择处理。
      }
    }
    if (keys.isEmpty()) return JSONUtil.toJsonStr(DEFAULT_KEYS);
    return JSONUtil.toJsonStr(keys);
  }

  /** 系统列 key 集合。 */
  public static boolean isSystem(String key) {
    for (String[] column : SYSTEM_COLUMNS) if (column[0].equals(key)) return true;
    return false;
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

  private Map<String, Object> defaults() {
    Map<String, Object> map = new LinkedHashMap<>();
    for (String[] column : SYSTEM_COLUMNS) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("key", column[0]);
      item.put("label", column[1]);
      item.put("type", "SYSTEM");
      map.put(column[0], item);
    }
    return map;
  }
}
