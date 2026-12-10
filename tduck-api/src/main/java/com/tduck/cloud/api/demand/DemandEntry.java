package com.tduck.cloud.api.demand;

import static com.tduck.cloud.api.demand.DemandStore.*;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.tduck.cloud.common.exception.BaseException;
import com.tduck.cloud.form.entity.UserFormDataEntity;
import com.tduck.cloud.form.entity.UserFormItemEntity;
import com.tduck.cloud.form.service.UserFormDataService;
import com.tduck.cloud.form.service.UserFormItemService;
import com.tduck.cloud.form.vo.FormFieldVO;
import java.io.ByteArrayOutputStream;
import java.sql.Timestamp;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 单据管理员在待我处理/需求总表录入需求：原答卷为正文正本，再生成 rm_demand。 */
@Service
@RequiredArgsConstructor
public class DemandEntry {
  /** 单批最多预览与导入行数。 */
  public static final int MAX_ROWS = 200;
  private static final int MAX_CELL = 5000;

  private final DemandStore store;
  private final DemandAccess access;
  private final DemandSubmission submission;
  private final DemandEntryValues values;
  private final DemandFormFields formFields;
  private final UserFormItemService items;
  private final UserFormDataService dataService;
  private final DemandNotices notices;

  /** 录入浮窗字段、选项与是否支持录入。 */
  public Map<String, Object> schema(String formKey, Long userId) {
    ensureEntry(formKey, userId);
    List<UserFormItemEntity> list = listItems(formKey);
    List<Map<String, Object>> fields = new ArrayList<>();
    for (UserFormItemEntity item : list) {
      String type = item.getType() == null ? "" : item.getType().name();
      List<Map<String, String>> options = DemandEntryValues.options(item);
      boolean choice =
          "RADIO".equals(type)
              || "SELECT".equals(type)
              || "CHECKBOX".equals(type)
              || "IMAGE_SELECT".equals(type);
      Map<String, Object> field = new LinkedHashMap<>();
      field.put("key", item.getFormItemId());
      field.put("label", item.getTextLabel());
      field.put("type", type);
      field.put("required", Boolean.TRUE.equals(item.getRequired()));
      field.put(
          "supported", DemandEntryValues.supported(item) && (!choice || !options.isEmpty()));
      field.put(
          "batchSupported",
          DemandEntryValues.batchSupported(item) && (!choice || !options.isEmpty()));
      field.put("multiple", DemandEntryValues.multiple(item));
      field.put("options", options);
      field.put("placeholder", item.getPlaceholder());
      if ("UPLOAD".equals(type) || "IMAGE_UPLOAD".equals(type)) uploadMeta(item, field);
      fields.add(field);
    }
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("formKey", formKey);
    result.put("formName", formName(formKey));
    result.put("fields", fields);
    return result;
  }

  /** 批量行预览：逐行解析、校验，不落库。 */
  public Map<String, Object> preview(String formKey, Map<String, Object> body, Long userId) {
    ensureEntry(formKey, userId);
    List<UserFormItemEntity> list = listItems(formKey);
    List<FormFieldVO> fields = fieldList(list);
    List<Map<String, Object>> rows = mapList(body == null ? null : body.get("rows"));
    if (rows.isEmpty()) throw new BaseException("没有可预览的数据");
    if (rows.size() > MAX_ROWS) throw new BaseException("单次最多导入 " + MAX_ROWS + " 条需求");
    List<Map<String, Object>> result = new ArrayList<>();
    for (int index = 0; index < rows.size(); index++) {
      Map<String, Object> row = rows.get(index);
      List<String> errors = new ArrayList<>();
      List<String> warnings = new ArrayList<>();
      List<String> missing = new ArrayList<>();
      Long submitterId = resolveSubmitter(submitterValue(row), userId, errors);
      Map<String, Object> original =
          values.build(list, asMap(row.get("values")), errors, warnings, missing);
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("index", index + 1);
      item.put("submitterId", submitterId == null ? null : String.valueOf(submitterId));
      item.put("submitterName", submitterId == null ? "" : access.name(submitterId));
      item.put("title", formFields.titleOf(fields, original));
      item.put("display", display(fields, original));
      item.put("errors", errors);
      item.put("warnings", warnings);
      item.put("missing", missing);
      item.put("valid", errors.isEmpty());
      result.add(item);
    }
    Map<String, Object> response = new LinkedHashMap<>();
    response.put("rows", result);
    return response;
  }

  /** 单条确认录入：重新校验后写原答卷与需求索引，同一事务提交。 */
  @Transactional(rollbackFor = Exception.class)
  public Map<String, Object> create(String formKey, Map<String, Object> body, Long operatorId) {
    ensureEntry(formKey, operatorId);
    List<UserFormItemEntity> list = listItems(formKey);
    List<FormFieldVO> fields = fieldList(list);
    List<String> errors = new ArrayList<>();
    Long submitterId = resolveSubmitter(submitterValue(body), operatorId, errors);
    if (!errors.isEmpty()) throw new BaseException(String.join("；", errors));
    Map<String, Object> original =
        values.build(
            list,
            asMap(body == null ? null : body.get("values")),
            errors,
            new ArrayList<>(),
            new ArrayList<>());
    if (!errors.isEmpty()) throw new BaseException(String.join("；", errors));
    List<String> broken = formFields.brokenAttachments(original);
    if (!broken.isEmpty())
      throw new BaseException("附件未上传成功，请重新上传：" + String.join("、", broken), 409);
    String title =
        body != null && body.get("title") != null && !body.get("title").toString().trim().isEmpty()
            ? clip(body.get("title").toString().trim(), 200)
            : formFields.titleOf(fields, original);
    String submitterName = access.name(submitterId);
    UserFormDataEntity entity = new UserFormDataEntity();
    entity.setFormKey(formKey);
    entity.setOriginalData(original);
    entity.setCreateBy(String.valueOf(submitterId));
    entity.setCompleteTime(0L);
    entity.setSubmitRequestIp("127.0.0.1");
    dataService.saveFormResult(entity);
    String dataId = String.valueOf(entity.getId());
    String department = formFields.snapshotJson(submitterId, false);
    String departmentKeys = formFields.snapshotKeysJson(submitterId, false);
    Map<String, Object> inserted =
        submission.insertDemand(
            formKey,
            dataId,
            submitterId,
            submitterName,
            false,
            operatorId,
            null,
            department,
            departmentKeys,
            title);
    String demandId = str(inserted.get("id"));
    String requestNo = str(inserted.get("requestNo"));
    String operatorName = access.name(operatorId);
    store.update(
        "INSERT INTO rm_demand_message(id,demand_id,author_id,author_name,kind,content) VALUES(?,?,?,?,?,?)",
        id(),
        demandId,
        operatorId,
        operatorName,
        "AUDIT",
        clip("管理员录入需求（录入人：" + operatorName + "，填报人：" + submitterName + "）", 1000));
    Map<String, Object> demand = new LinkedHashMap<>();
    demand.put("id", demandId);
    demand.put("formKey", formKey);
    demand.put("title", title);
    demand.put("submitterId", submitterId);
    demand.put("submitterName", submitterName);
    demand.put("department", department);
    demand.put("createTime", new Timestamp(System.currentTimeMillis()));
    demand.put("requestNo", requestNo);
    demand.put("anonymous", false);
    notices.entry(demand, submitterId, operatorId);
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("id", demandId);
    result.put("requestNo", requestNo);
    result.put("title", title);
    result.put("submitterId", String.valueOf(submitterId));
    result.put("submitterName", submitterName);
    return result;
  }

  /** 生成导入模板：首列填报人，其余列按题目顺序；第二个 sheet 为填写说明。 */
  public TemplateFile template(String formKey, Long userId) {
    ensureEntry(formKey, userId);
    List<UserFormItemEntity> list = listItems(formKey);
    String formName = formName(formKey);
    List<UserFormItemEntity> supported = new ArrayList<>();
    for (UserFormItemEntity item : list) if (templateSupported(item)) supported.add(item);
    try (XSSFWorkbook workbook = new XSSFWorkbook()) {
      XSSFSheet sheet = workbook.createSheet("录入模板");
      CellStyle header = headerStyle(workbook);
      Row head = sheet.createRow(0);
      cell(head, 0, "填报人", header);
      sheet.setColumnWidth(0, 16 * 256);
      Map<String, Integer> optionColumns = new LinkedHashMap<>();
      for (int i = 0; i < supported.size(); i++) {
        cell(head, i + 1, supported.get(i).getTextLabel(), header);
        sheet.setColumnWidth(i + 1, 26 * 256);
        applyChoiceValidation(workbook, sheet, i + 1, supported.get(i), optionColumns);
      }
      sheet.createFreezePane(0, 1);
      Sheet note = workbook.createSheet("填写说明");
      Row noteHead = note.createRow(0);
      String[] noteHeaders = {"题目", "是否必填", "题型", "可填值/说明"};
      for (int i = 0; i < noteHeaders.length; i++) cell(noteHead, i, noteHeaders[i], header);
      note.setColumnWidth(0, 26 * 256);
      note.setColumnWidth(1, 12 * 256);
      note.setColumnWidth(2, 16 * 256);
      note.setColumnWidth(3, 60 * 256);
      int rowIndex = 1;
      for (UserFormItemEntity item : list) {
        Row row = note.createRow(rowIndex++);
        cell(row, 0, item.getTextLabel(), null);
        cell(row, 1, Boolean.TRUE.equals(item.getRequired()) ? "必填" : "选填", null);
        cell(row, 2, item.getType() == null ? "" : item.getType().getDesc(), null);
        String options = optionText(item);
        String text;
        if (DemandEntryValues.batchSupported(item)) {
          if (DemandEntryValues.choice(item) && options.isEmpty()) {
            text = "选项无法解析，暂不支持录入，请在填报页填写";
          } else if (options.isEmpty()) text = "自由填写";
          else if (isMultipleChoice(item)) text = options + "（可多选，多个用英文逗号分隔）";
          else text = options + "（可直接从下拉选择）";
        } else if (isUpload(item)) {
          text = "表格不支持附件；必填附件请在核对预览中点击“编辑”上传";
        } else {
          text = "暂不支持批量录入，请在录入浮窗或填报页填写";
        }
        cell(row, 3, text, null);
      }
      Row tip = note.createRow(rowIndex);
      cell(tip, 0, "说明", null);
      cell(
          tip,
          1,
          "首列填报人填姓名或工号；留空时默认为录入人。附件/图片上传题不支持批量导入，必填附件请在核对预览中逐行点击“编辑”上传后再导入。",
          null);
      note.createFreezePane(0, 1);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      workbook.write(out);
      return new TemplateFile(out.toByteArray(), formName);
    } catch (Exception error) {
      throw new BaseException("模板生成失败，请稍后重试", error);
    }
  }

  /** 单选/下拉/多选与整分评分列加下拉选项；只作填写辅助，不阻止手输或粘贴。 */
  private void applyChoiceValidation(
      XSSFWorkbook workbook,
      XSSFSheet sheet,
      int column,
      UserFormItemEntity item,
      Map<String, Integer> optionColumns) {
    String type = item.getType() == null ? "" : item.getType().name();
    boolean multiple = "CHECKBOX".equals(type);
    List<String> options = new ArrayList<>();
    if ("RADIO".equals(type) || "SELECT".equals(type) || multiple) {
      for (Map<String, String> option : DemandEntryValues.options(item)) {
        String label = option.get("label");
        if (label != null && !label.trim().isEmpty()) options.add(label.trim());
      }
    } else if ("RATE".equals(type)) {
      if (rateAllowsHalf(item)) return;
      int max = rateMax(item);
      for (int i = 1; i <= max; i++) options.add(String.valueOf(i));
    } else {
      return;
    }
    if (options.isEmpty()) return;
    DataValidationHelper helper = sheet.getDataValidationHelper();
    DataValidationConstraint constraint =
        inlineable(options)
            ? helper.createExplicitListConstraint(options.toArray(new String[0]))
            : helper.createFormulaListConstraint(
                optionFormula(workbook, item, options, optionColumns));
    CellRangeAddressList range = new CellRangeAddressList(1, MAX_ROWS + 1, column, column);
    DataValidation validation = helper.createValidation(constraint, range);
    validation.setShowErrorBox(false);
    validation.setSuppressDropDownArrow(true);
    if (multiple) {
      // 多选下拉只能选一个值，其余选项需手动补充；用输入提示说明可多填。
      validation.setShowPromptBox(true);
      validation.createPromptBox("多选可填多个", "可从下拉选择一个，其余选项用英文逗号补充，例如：男,女");
    }
    sheet.addValidationData(validation);
  }

  private boolean inlineable(List<String> options) {
    int length = 0;
    for (String option : options) {
      if (option.contains(",") || option.contains("\n")) return false;
      length += option.length() + 1;
    }
    return length <= 250;
  }

  /** 选项过长时写入隐藏“选项”工作表，用区域公式引用。 */
  private String optionFormula(
      XSSFWorkbook workbook,
      UserFormItemEntity item,
      List<String> options,
      Map<String, Integer> optionColumns) {
    XSSFSheet optionsSheet = workbook.getSheet("选项");
    if (optionsSheet == null) {
      optionsSheet = workbook.createSheet("选项");
      workbook.setSheetHidden(workbook.getSheetIndex(optionsSheet), true);
    }
    String key = item.getFormItemId() == null ? "" : item.getFormItemId();
    Integer column = optionColumns.get(key);
    if (column == null) {
      column = optionColumns.size();
      optionColumns.put(key, column);
      for (int i = 0; i < options.size(); i++) {
        Row row = optionsSheet.getRow(i);
        if (row == null) row = optionsSheet.createRow(i);
        cell(row, column, options.get(i), null);
      }
    }
    String letter = CellReference.convertNumToColString(column);
    return "'选项'!$" + letter + "$1:$" + letter + "$" + options.size();
  }

  /** 与 schema 的 batchSupported 对齐：无选项的选择题不生成模板列，避免填写后被丢弃。 */
  private boolean templateSupported(UserFormItemEntity item) {
    if (!DemandEntryValues.batchSupported(item)) return false;
    return !DemandEntryValues.choice(item) || !DemandEntryValues.options(item).isEmpty();
  }

  private boolean isUpload(UserFormItemEntity item) {
    return item.getType() != null
        && ("UPLOAD".equals(item.getType().name()) || "IMAGE_UPLOAD".equals(item.getType().name()));
  }

  private boolean isMultipleChoice(UserFormItemEntity item) {
    return item.getType() != null
        && ("CHECKBOX".equals(item.getType().name())
            || "IMAGE_SELECT".equals(item.getType().name()));
  }

  private int rateMax(UserFormItemEntity item) {
    Object value = item.getScheme() == null ? null : item.getScheme().get("max");
    int max = integer(value, 5);
    return max > 0 && max <= 20 ? max : 5;
  }

  private boolean rateAllowsHalf(UserFormItemEntity item) {
    Object value = item.getScheme() == null ? null : item.getScheme().get("allowHalf");
    if (value == null) value = item.getScheme() == null ? null : item.getScheme().get("allow-half");
    return Boolean.TRUE.equals(value) || "true".equals(String.valueOf(value));
  }

  /** 模板文件与收集单名称，供控制器生成下载文件名。 */
  public static class TemplateFile {
    public final byte[] bytes;
    public final String formName;

    TemplateFile(byte[] bytes, String formName) {
      this.bytes = bytes;
      this.formName = formName;
    }
  }

  /** 录入浮窗填报人搜索：仅本收集单管理员可用，避免复用后台用户管理权限。 */
  public List<Map<String, Object>> users(String formKey, String keyword, Long userId) {
    ensureEntry(formKey, userId);
    String q = keyword == null ? "" : keyword.trim();
    String like = "%" + q + "%";
    return store.rows(
        "SELECT id,name FROM ac_user WHERE deleted=FALSE AND (name LIKE ? OR CAST(id AS CHAR) LIKE ?) ORDER BY name LIMIT 200",
        like,
        like);
  }

  private void ensureEntry(String formKey, Long userId) {
    access.requireEnabled();
    if (userId == null) throw new BaseException("请先登录", 401);
    if (formKey == null || formKey.trim().isEmpty()) throw new BaseException("收集单不能为空");
    access.requireManage(formKey, userId);
    Map<String, Object> form = access.form(formKey);
    if (form == null) throw new BaseException("该收集单未启用需求流程");
    Map<String, Object> bill =
        store.one("SELECT form_key,name,is_deleted FROM fm_user_form WHERE form_key=?", formKey);
    if (bill == null || flag(bill.get("isDeleted"))) throw new BaseException("该收集单已删除");
    if (flag(form.get("voided"))) throw new BaseException("该收集单已作废");
  }

  private List<UserFormItemEntity> listItems(String formKey) {
    List<UserFormItemEntity> list =
        new ArrayList<>(
            items.list(
                Wrappers.<UserFormItemEntity>lambdaQuery()
                    .eq(UserFormItemEntity::getFormKey, formKey)
                    .orderByAsc(UserFormItemEntity::getSort)));
    list.removeIf(
        item ->
            item == null
                || item.getFormItemId() == null
                || item.getType() == null
                || Boolean.TRUE.equals(item.getDisplayType())
                || Boolean.TRUE.equals(item.getHideType())
                || formFields.isDepartmentField(new FormFieldVO(item)));
    return list;
  }

  private List<FormFieldVO> fieldList(List<UserFormItemEntity> items) {
    List<FormFieldVO> fields = new ArrayList<>();
    for (UserFormItemEntity item : items) fields.add(new FormFieldVO(item));
    return fields;
  }

  private List<Map<String, Object>> display(List<FormFieldVO> fields, Map<String, Object> data) {
    List<Map<String, Object>> rows = new ArrayList<>();
    for (FormFieldVO field : fields) {
      if (formFields.isDepartmentField(field)) continue;
      String text = formFields.displayValue(field, data);
      if (text == null || text.trim().isEmpty()) continue;
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("label", field.getLabel());
      row.put("text", text);
      rows.add(row);
    }
    return rows;
  }

  private String formName(String formKey) {
    Map<String, Object> row = store.one("SELECT name FROM fm_user_form WHERE form_key=?", formKey);
    String name = row == null ? "" : str(row.get("name")).trim();
    return name.isEmpty() ? formKey : name;
  }

  private Object submitterValue(Map<String, Object> row) {
    if (row == null) return null;
    Object value = row.get("submitterId");
    if (value == null || value.toString().trim().isEmpty()) value = row.get("submitter");
    return value;
  }

  /** 填报人支持工号或姓名；姓名重名时要求填工号，留空默认为录入人。 */
  private Long resolveSubmitter(Object raw, Long operatorId, List<String> errors) {
    if (raw == null || raw.toString().trim().isEmpty()) return operatorId;
    String text = raw.toString().trim();
    Long userId = null;
    if (text.matches("\\d+")) {
      Long candidate = Long.valueOf(text);
      if (store.count("SELECT COUNT(*) FROM ac_user WHERE id=? AND deleted=FALSE", candidate) > 0)
        userId = candidate;
    }
    if (userId == null) {
      List<Map<String, Object>> matches =
          store.rows("SELECT id,name FROM ac_user WHERE deleted=FALSE AND name=?", text);
      if (matches.size() == 1) userId = number(matches.get(0).get("id"));
      else if (matches.isEmpty()) errors.add("填报人不存在：" + text);
      else errors.add("填报人姓名重名，请填写工号：" + text);
    }
    if (userId != null) access.requireActive(userId);
    return userId;
  }

  private String optionText(UserFormItemEntity item) {
    List<Map<String, String>> options = DemandEntryValues.options(item);
    if (options.isEmpty()) return "";
    List<String> labels = new ArrayList<>();
    for (Map<String, String> option : options) labels.add(option.get("label"));
    return String.join(" / ", labels);
  }

  /** 浮窗上传控件需要的元数据，取自原表单 scheme 的根级与 config。 */
  private void uploadMeta(UserFormItemEntity item, Map<String, Object> field) {
    Map<String, Object> scheme =
        item.getScheme() == null ? Collections.emptyMap() : item.getScheme();
    Object accept = scheme.get("accept");
    StringBuilder acceptText = new StringBuilder();
    if (accept instanceof Collection) {
      for (Object value : (Collection<?>) accept) {
        if (value == null) continue;
        String part = value.toString().trim();
        if (part.isEmpty()) continue;
        if (acceptText.length() > 0) acceptText.append(',');
        acceptText.append(part);
      }
    } else if (accept != null && !accept.toString().trim().isEmpty()) {
      acceptText.append(accept.toString().trim());
    }
    boolean image = item.getType() != null && "IMAGE_UPLOAD".equals(item.getType().name());
    if (acceptText.length() == 0 && image) acceptText.append("image/*");
    Object config = scheme.get("config");
    Map<?, ?> map = config instanceof Map ? (Map<?, ?>) config : Collections.emptyMap();
    field.put("accept", acceptText.toString());
    field.put("limit", integer(scheme.get("limit"), 2));
    field.put("fileSize", integer(map.get("fileSize"), 10));
    String unit = str(map.get("sizeUnit")).trim();
    field.put("sizeUnit", unit.isEmpty() ? "MB" : unit);
    String button = str(map.get("buttonText")).trim();
    field.put("buttonText", button.isEmpty() ? "点击上传" : button);
  }

  private static int integer(Object value, int fallback) {
    if (value == null) return fallback;
    try {
      return Integer.parseInt(value.toString().trim());
    } catch (Exception ignored) {
      return fallback;
    }
  }

  private CellStyle headerStyle(Workbook workbook) {
    CellStyle style = workbook.createCellStyle();
    Font font = workbook.createFont();
    font.setBold(true);
    style.setFont(font);
    style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
    style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
    return style;
  }

  private void cell(Row row, int index, String value, CellStyle style) {
    Cell cell = row.createCell(index);
    cell.setCellValue(value == null ? "" : value);
    if (style != null) cell.setCellStyle(style);
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> asMap(Object value) {
    return value instanceof Map ? (Map<String, Object>) value : Collections.emptyMap();
  }

  @SuppressWarnings("unchecked")
  private List<Map<String, Object>> mapList(Object value) {
    List<Map<String, Object>> rows = new ArrayList<>();
    if (!(value instanceof List)) return rows;
    for (Object item : (List<?>) value)
      if (item instanceof Map) rows.add((Map<String, Object>) item);
    return rows;
  }

  private String clip(String value, int max) {
    if (value == null) return "";
    return value.length() <= max ? value : value.substring(0, max);
  }

  private static String str(Object value) {
    return value == null ? "" : value.toString();
  }
}
