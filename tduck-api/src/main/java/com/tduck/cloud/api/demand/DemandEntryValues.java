package com.tduck.cloud.api.demand;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.NumberUtil;
import com.tduck.cloud.form.entity.UserFormItemEntity;
import com.tduck.cloud.form.entity.struct.ImageSelectSchemaStruct;
import com.tduck.cloud.form.entity.struct.OptionSchemaStruct;
import com.tduck.cloud.form.util.FormDataImportUtils;
import com.tduck.cloud.storage.cloud.OssStorageFactory;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 管理员录入的接口值转原答卷 originalData，复用原表单导入的选项与题型转换。 */
@Service
@RequiredArgsConstructor
public class DemandEntryValues {
  /** 录入浮窗支持的题型；附件类可在浮窗上传，但不能作为表格列批量导入。 */
  public static final Set<String> SUPPORTED =
      new LinkedHashSet<>(
          Arrays.asList(
              "INPUT",
              "TEXTAREA",
              "NUMBER",
              "DATE",
              "RADIO",
              "SELECT",
              "CHECKBOX",
              "IMAGE_SELECT",
              "RATE",
              "SLIDER",
              "PHONE_VERIFICATION",
              "UPLOAD",
              "IMAGE_UPLOAD"));

  /** 批量模板与列映射支持的题型；表格无法携带文件，附件只在浮窗或填报页上传。 */
  public static final Set<String> BATCH_SUPPORTED =
      new LinkedHashSet<>(
          Arrays.asList(
              "INPUT",
              "TEXTAREA",
              "NUMBER",
              "DATE",
              "RADIO",
              "SELECT",
              "CHECKBOX",
              "IMAGE_SELECT",
              "RATE",
              "SLIDER",
              "PHONE_VERIFICATION"));

  private static final Set<String> UPLOAD_TYPES =
      new LinkedHashSet<>(Arrays.asList("UPLOAD", "IMAGE_UPLOAD"));

  private static final Set<String> SINGLE_CHOICE =
      new LinkedHashSet<>(Arrays.asList("RADIO", "SELECT", "IMAGE_SELECT"));
  private static final String LABEL_SUFFIX = "label";

  private final FormDataImportUtils importUtils;

  public static boolean supported(UserFormItemEntity item) {
    return item != null && item.getType() != null && SUPPORTED.contains(item.getType().name());
  }

  /** 批量模板与列映射使用；附件题返回 false。 */
  public static boolean batchSupported(UserFormItemEntity item) {
    return item != null
        && item.getType() != null
        && BATCH_SUPPORTED.contains(item.getType().name());
  }

  /** 依赖固定选项的题型；选项无法解析时与原表单一样视为不可录入。 */
  public static boolean choice(UserFormItemEntity item) {
    if (item == null || item.getType() == null) return false;
    String type = item.getType().name();
    return SINGLE_CHOICE.contains(type) || "CHECKBOX".equals(type);
  }

  public static boolean multiple(UserFormItemEntity item) {
    if (item == null || item.getType() == null) return false;
    if ("CHECKBOX".equals(item.getType().name())) return true;
    if (!"IMAGE_SELECT".equals(item.getType().name())) return false;
    try {
      ImageSelectSchemaStruct schema =
          BeanUtil.toBean(item.getScheme(), ImageSelectSchemaStruct.class);
      return schema.isMultiple();
    } catch (Exception ignored) {
      return false;
    }
  }

  public static List<Map<String, String>> options(UserFormItemEntity item) {
    List<Map<String, String>> list = new ArrayList<>();
    if (item == null || item.getScheme() == null) return list;
    try {
      OptionSchemaStruct schema = BeanUtil.toBean(item.getScheme(), OptionSchemaStruct.class);
      if (schema.getConfig() == null || schema.getConfig().getOptions() == null) return list;
      for (OptionSchemaStruct.Option option : schema.getConfig().getOptions()) {
        if (option == null || option.getValue() == null) continue;
        Map<String, String> row = new LinkedHashMap<>();
        row.put("label", option.getLabel() == null ? option.getValue() : option.getLabel());
        row.put("value", option.getValue());
        list.add(row);
      }
    } catch (Exception ignored) {
      // 动态字典或结构异常时按无选项处理，页面提示该题暂不支持录入。
    }
    return list;
  }

  /**
   * 按题目顺序把接口值转换为 originalData；必填与选项错误写入 errors，不抛异常。
   *
   * @param missing 必填但为空的题目名称；用于预览区分“待补充”和“待修正”。
   */
  public Map<String, Object> build(
      List<UserFormItemEntity> items,
      Map<String, Object> values,
      List<String> errors,
      List<String> warnings,
      List<String> missing) {
    Map<String, Object> original = new LinkedHashMap<>();
    if (items == null) return original;
    Map<String, Object> source = values == null ? Collections.emptyMap() : values;
    for (UserFormItemEntity item : items) {
      if (item == null || item.getFormItemId() == null) continue;
      String type = item.getType() == null ? "" : item.getType().name();
      String label = item.getTextLabel();
      Object raw = source.get(item.getFormItemId());
      boolean required = Boolean.TRUE.equals(item.getRequired());
      if (!SUPPORTED.contains(type)) {
        if (required && blank(raw)) warnings.add("“" + label + "”暂不支持录入，已跳过必填校验");
        else if (!blank(raw)) warnings.add("“" + label + "”暂不支持录入，已忽略填写内容");
        continue;
      }
      if (UPLOAD_TYPES.contains(type)) {
        if (blank(raw)) {
          if (required) {
            errors.add("请上传：" + label);
            missing.add(label);
          }
          continue;
        }
        List<Map<String, String>> files = uploads(raw, label, errors);
        if (!files.isEmpty()) original.put(item.getFormItemId(), files);
        continue;
      }
      if (choice(item) && options(item).isEmpty()) {
        // 动态字典等无法解析选项的题与原表单一致：不参与录入，也不阻断必填。
        if (blank(raw)) {
          if (required) warnings.add("“" + label + "”暂不支持录入，已跳过必填校验");
        } else {
          warnings.add("“" + label + "”暂不支持录入，已忽略填写内容");
        }
        continue;
      }
      if (blank(raw)) {
        if (required) {
          errors.add("请填写：" + label);
          missing.add(label);
        }
        continue;
      }
      if (("CHECKBOX".equals(type))
          || ("IMAGE_SELECT".equals(type) && multiple(item))) {
        List<Map<String, String>> options = options(item);
        if (options.isEmpty()) {
          errors.add("“" + label + "”没有可选项，暂不支持录入");
          continue;
        }
        // 先按整串匹配，兼容选项文字本身含逗号、顿号等分隔符的情况。
        List<String> textList =
            raw instanceof CharSequence && find(options, raw.toString()) != null
                ? Collections.singletonList(raw.toString().trim())
                : texts(raw);
        List<String> labels = new ArrayList<>();
        List<String> optionValues = new ArrayList<>();
        for (String text : textList) {
          Map<String, String> option = find(options, text);
          if (option == null) {
            errors.add("“" + label + "”的选项不存在：" + text);
            break;
          }
          optionValues.add(option.get("value"));
          labels.add(option.get("label"));
        }
        if (labels.size() != textList.size()) continue;
        if (optionValues.isEmpty()) {
          errors.add("请选择：" + label);
          missing.add(label);
          continue;
        }
        original.put(item.getFormItemId(), optionValues);
        original.put(item.getFormItemId() + LABEL_SUFFIX, labels);
      } else if (SINGLE_CHOICE.contains(type)) {
        List<Map<String, String>> options = options(item);
        if (options.isEmpty()) {
          errors.add("“" + label + "”没有可选项，暂不支持录入");
          continue;
        }
        String text = first(raw);
        Map<String, String> option = find(options, text);
        if (option == null) {
          errors.add("“" + label + "”的选项不存在：" + text);
          continue;
        }
        putSingle(original, item.getFormItemId(), option);
      } else {
        String text = raw instanceof Collection ? String.join(",", texts(raw)) : raw.toString().trim();
        Map<String, Object> row = new LinkedHashMap<>();
        importUtils.handleField(item, text, row);
        if (row.containsKey(item.getFormItemId())) original.putAll(row);
        else errors.add("“" + label + "”填写值无法识别：" + text);
      }
    }
    return original;
  }

  /** 附件值统一转成原表单保存的 [{name,url}]，只接受本平台存储地址。 */
  private List<Map<String, String>> uploads(Object raw, String label, List<String> errors) {
    List<Map<String, String>> files = new ArrayList<>();
    if (raw instanceof Collection) {
      for (Object entry : (Collection<?>) raw) addUpload(entry, label, files, errors);
      return files;
    }
    addUpload(raw, label, files, errors);
    return files;
  }

  private void addUpload(
      Object entry, String label, List<Map<String, String>> files, List<String> errors) {
    if (entry == null) return;
    if (entry instanceof Map) {
      Map<?, ?> map = (Map<?, ?>) entry;
      String url = map.get("url") == null ? "" : map.get("url").toString().trim();
      String name = map.get("name") == null ? "" : map.get("name").toString().trim();
      addUploadUrl(name, url, label, files, errors);
      return;
    }
    for (String part : entry.toString().split("[,，、;；\\n]")) {
      addUploadUrl("", part.trim(), label, files, errors);
    }
  }

  private void addUploadUrl(
      String name,
      String url,
      String label,
      List<Map<String, String>> files,
      List<String> errors) {
    if (url.isEmpty()) {
      errors.add("“" + label + "”的附件缺少地址，请重新上传");
      return;
    }
    if (!allowedUploadUrl(url)) {
      errors.add("“" + label + "”的附件地址无效：" + url);
      return;
    }
    Map<String, String> file = new LinkedHashMap<>();
    file.put("name", name.isEmpty() ? fileName(url) : name);
    file.put("url", url);
    files.add(file);
  }

  /** 优先走存储配置校验；单元测试无存储上下文时退化为相对路径校验。 */
  private static boolean allowedUploadUrl(String url) {
    String text = url == null ? "" : url.trim();
    if (text.isEmpty()) return false;
    try {
      if (OssStorageFactory.isAllowedStorageUrl(text)) return true;
    } catch (Exception ignored) {
      // 无存储配置时退化为相对路径校验。
    }
    return text.startsWith("/u/") || text.startsWith("/file/");
  }

  private static String fileName(String url) {
    int index = url.lastIndexOf('/');
    String name = index >= 0 ? url.substring(index + 1) : url;
    return name.isEmpty() ? url : name;
  }

  private void putSingle(Map<String, Object> original, String key, Map<String, String> option) {
    String value = option.get("value");
    original.put(key, NumberUtil.isNumber(value) ? Integer.valueOf(value) : value);
    original.put(key + LABEL_SUFFIX, option.get("label"));
  }

  private Map<String, String> find(List<Map<String, String>> options, String text) {
    String value = text == null ? "" : text.trim();
    for (Map<String, String> option : options)
      if (value.equals(option.get("label")) || value.equals(option.get("value"))) return option;
    return null;
  }

  private List<String> texts(Object raw) {
    List<String> list = new ArrayList<>();
    if (raw == null) return list;
    if (raw instanceof Collection) {
      for (Object item : (Collection<?>) raw) addText(list, item);
      return list;
    }
    if (raw.getClass().isArray()) {
      int length = java.lang.reflect.Array.getLength(raw);
      for (int i = 0; i < length; i++) addText(list, java.lang.reflect.Array.get(raw, i));
      return list;
    }
    String text = raw.toString().trim();
    if (text.isEmpty()) return list;
    for (String item : text.split("[,，、;；\\n]")) addText(list, item);
    return list;
  }

  private void addText(List<String> list, Object value) {
    if (value == null) return;
    String text = value.toString().trim();
    if (!text.isEmpty()) list.add(text);
  }

  private String first(Object raw) {
    List<String> list = texts(raw);
    return list.isEmpty() ? "" : list.get(0);
  }

  private static boolean blank(Object value) {
    if (value == null) return true;
    if (value instanceof CharSequence) return value.toString().trim().isEmpty();
    if (value instanceof Collection) {
      for (Object item : (Collection<?>) value) if (!blank(item)) return false;
      return true;
    }
    if (value.getClass().isArray()) {
      int length = java.lang.reflect.Array.getLength(value);
      if (length == 0) return true;
      for (int i = 0; i < length; i++)
        if (!blank(java.lang.reflect.Array.get(value, i))) return false;
      return true;
    }
    return false;
  }
}
