package com.tduck.cloud.api.demand;

import static com.tduck.cloud.api.demand.DemandStore.*;

import com.tduck.cloud.common.exception.BaseException;
import com.tduck.cloud.form.service.UserFormItemService;
import com.tduck.cloud.form.vo.FormFieldVO;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 需求列表、分派、回复、采纳与实施进度服务。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DemandWorkflow {
  private final DemandStore store;
  private final DemandAccess access;
  private final UserFormItemService fields;
  private final DemandFormFields formFields;
  private final DemandNotices notices;
  private final DemandApproval approval;
  private final DemandColumnConfig columnConfig;
  private final DemandProperties properties;
  private static final String FROM =
      " FROM rm_demand d JOIN fm_user_form f ON f.form_key=d.form_key";
  private static final String ROW_SELECT =
      "SELECT d.id,d.form_key,d.request_no,d.title,d.submitter_id,d.submitter_name,d.submitted_by,d.department,d.anonymous,d.handler_id,d.decision,d.progress,d.reason,d.completion,d.create_time,d.update_time,d.public_version,d.publication_skipped,d.followup_at AS followup_at,d.approval_status,d.approval_mode,d.approval_step,d.revision,d.due_at,d.due_warn_at,d.extension_status,d.extension_due_at,d.urge_count,d.urged_at,c.handle_days,c.due_warn_hours,c.collect_only,f.name AS form_name,h.name AS handler_name,pub.published AS publication_published,pub.archived_at AS publication_archived_at,pub.deleted_at AS publication_deleted_at,pub.version AS publication_version,(SELECT MAX(m.create_time) FROM rm_demand_message m WHERE m.demand_id=d.id AND m.kind='REPLY') AS reply_time,CASE WHEN c.collect_only=TRUE THEN CASE WHEN r.seen_version IS NULL OR r.seen_version<d.public_version THEN TRUE ELSE FALSE END ELSE d.public_version>COALESCE(r.seen_version,1) END AS unread"
          + FROM
          + " LEFT JOIN rm_demand_form c ON c.form_key=d.form_key LEFT JOIN ac_user h ON h.id=d.handler_id LEFT JOIN rm_demand_publication pub ON pub.demand_id=d.id LEFT JOIN rm_demand_read r ON r.object_type='DEMAND' AND r.object_id=d.id AND r.user_id=?";
  /** 兼容旧调用：未指定状态时按全部处理。 */
  public Map<String, Object> list(
      Long userId,
      String scope,
      String keyword,
      String decision,
      String progress,
      String formKey,
      String handlerId,
      String submitStart,
      String submitEnd,
      int page,
      int size) {
    return list(
        userId,
        scope,
        "all",
        keyword,
        decision,
        progress,
        formKey,
        handlerId,
        submitStart,
        submitEnd,
        page,
        size);
  }
  /** 分页查询，按权限过滤后再统计数量。 */
  public Map<String, Object> list(
      Long userId,
      String scope,
      String status,
      String keyword,
      String decision,
      String progress,
      String formKey,
      String handlerId,
      String submitStart,
      String submitEnd,
      int page,
      int size) {
    return list(
        userId,
        scope,
        status,
        keyword,
        decision,
        progress,
        formKey,
        handlerId,
        submitStart,
        submitEnd,
        null,
        null,
        page,
        size);
  }
  /** 兼容旧调用：不带待我处理页签口径。 */
  public Map<String, Object> list(
      Long userId,
      String scope,
      String status,
      String keyword,
      String decision,
      String progress,
      String formKey,
      String handlerId,
      String submitStart,
      String submitEnd,
      String dueStatus,
      int page,
      int size) {
    return list(
        userId,
        scope,
        status,
        keyword,
        decision,
        progress,
        formKey,
        handlerId,
        submitStart,
        submitEnd,
        dueStatus,
        null,
        page,
        size);
  }
  /** 分页查询，支持处理时限状态与待我处理页签口径。 */
  public Map<String, Object> list(
      Long userId,
      String scope,
      String status,
      String keyword,
      String decision,
      String progress,
      String formKey,
      String handlerId,
      String submitStart,
      String submitEnd,
      String dueStatus,
      String view,
      int page,
      int size) {
    return list(
        userId,
        scope,
        status,
        keyword,
        decision,
        progress,
        formKey,
        handlerId,
        submitStart,
        submitEnd,
        dueStatus,
        view,
        Collections.emptyMap(),
        page,
        size);
  }
  /** 分页查询，支持处理时限状态、待我处理页签口径与扩展列筛选（含表单题目筛选）。 */
  public Map<String, Object> list(
      Long userId,
      String scope,
      String status,
      String keyword,
      String decision,
      String progress,
      String formKey,
      String handlerId,
      String submitStart,
      String submitEnd,
      String dueStatus,
      String view,
      Map<String, String> filters,
      int page,
      int size) {
    access.requireEnabled();
    if (userId == null) throw new BaseException("请先登录", 401);
    Query query =
        applyFieldFilters(
            query(
                userId,
                scope,
                status,
                keyword,
                decision,
                progress,
                formKey,
                handlerId,
                submitStart,
                submitEnd,
                dueStatus,
                view,
                filters),
            formKey,
            filters == null ? null : filters.get("fieldFilters"));
    long total = store.count("SELECT COUNT(*)" + FROM + query.where, query.args.toArray());
    int limit = Math.min(100, Math.max(1, size));
    int current = Math.max(1, page);
    List<Object> rowArgs = new ArrayList<>();
    rowArgs.add(userId);
    rowArgs.addAll(query.args);
    rowArgs.add(limit);
    rowArgs.add((current - 1) * limit);
    List<Map<String, Object>> rows =
        store.rows(
            ROW_SELECT + query.where + " ORDER BY d.create_time DESC,d.id LIMIT ? OFFSET ?",
            rowArgs.toArray());
    decorate(rows, userId, scope);
    applyColumnValues(rows);
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("rows", rows);
    result.put("total", total);
    return result;
  }
  /** 兼容旧调用：未指定状态时按全部处理。 */
  public Map<String, Object> exportRows(
      Long userId,
      String scope,
      String keyword,
      String decision,
      String progress,
      String formKey,
      String handlerId,
      String submitStart,
      String submitEnd,
      int maxRows) {
    return exportRows(
        userId,
        scope,
        "all",
        keyword,
        decision,
        progress,
        formKey,
        handlerId,
        submitStart,
        submitEnd,
        maxRows);
  }
  /** 导出复用同一权限与筛选条件，最多读取上限加一行用于判断截断。 */
  public Map<String, Object> exportRows(
      Long userId,
      String scope,
      String status,
      String keyword,
      String decision,
      String progress,
      String formKey,
      String handlerId,
      String submitStart,
      String submitEnd,
      int maxRows) {
    return exportRows(
        userId,
        scope,
        status,
        keyword,
        decision,
        progress,
        formKey,
        handlerId,
        submitStart,
        submitEnd,
        null,
        null,
        maxRows);
  }
  /** 兼容旧调用：不带待我处理页签口径。 */
  public Map<String, Object> exportRows(
      Long userId,
      String scope,
      String status,
      String keyword,
      String decision,
      String progress,
      String formKey,
      String handlerId,
      String submitStart,
      String submitEnd,
      String dueStatus,
      int maxRows) {
    return exportRows(
        userId,
        scope,
        status,
        keyword,
        decision,
        progress,
        formKey,
        handlerId,
        submitStart,
        submitEnd,
        dueStatus,
        null,
        maxRows);
  }
  /** 导出复用同一权限与筛选条件，支持处理时限状态与待我处理页签口径。 */
  public Map<String, Object> exportRows(
      Long userId,
      String scope,
      String status,
      String keyword,
      String decision,
      String progress,
      String formKey,
      String handlerId,
      String submitStart,
      String submitEnd,
      String dueStatus,
      String view,
      int maxRows) {
    return exportRows(
        userId,
        scope,
        status,
        keyword,
        decision,
        progress,
        formKey,
        handlerId,
        submitStart,
        submitEnd,
        dueStatus,
        view,
        Collections.emptyMap(),
        maxRows);
  }
  /** 导出复用同一权限与筛选条件，支持扩展列筛选（含表单题目筛选）。 */
  public Map<String, Object> exportRows(
      Long userId,
      String scope,
      String status,
      String keyword,
      String decision,
      String progress,
      String formKey,
      String handlerId,
      String submitStart,
      String submitEnd,
      String dueStatus,
      String view,
      Map<String, String> filters,
      int maxRows) {
    access.requireEnabled();
    if (userId == null) throw new BaseException("请先登录", 401);
    Query query =
        applyFieldFilters(
            query(
                userId,
                scope,
                status,
                keyword,
                decision,
                progress,
                formKey,
                handlerId,
                submitStart,
                submitEnd,
                dueStatus,
                view,
                filters),
            formKey,
            filters == null ? null : filters.get("fieldFilters"));
    List<Object> rowArgs = new ArrayList<>();
    rowArgs.add(userId);
    rowArgs.addAll(query.args);
    rowArgs.add(Math.max(1, maxRows) + 1);
    List<Map<String, Object>> rows =
        store.rows(
            ROW_SELECT + query.where + " ORDER BY d.create_time DESC,d.id LIMIT ?",
            rowArgs.toArray());
    boolean truncated = rows.size() > maxRows;
    if (truncated) rows = new ArrayList<>(rows.subList(0, maxRows));
    decorate(rows, userId, scope);
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("rows", rows);
    result.put("truncated", truncated);
    return result;
  }

  /** 按收集单列配置补充当前页行的表单字段显示值，避免逐行查询。 */
  private void applyColumnValues(List<Map<String, Object>> rows) {
    if (rows == null || rows.isEmpty()) return;
    Set<String> formKeys = new LinkedHashSet<>();
    for (Map<String, Object> row : rows) formKeys.add(String.valueOf(row.get("formKey")));
    Map<String, List<String>> visibleKeys = new LinkedHashMap<>();
    Map<String, List<FormFieldVO>> fieldCache = new LinkedHashMap<>();
    for (String key : formKeys) {
      Map<String, Object> config =
          store.one("SELECT column_config FROM rm_demand_form WHERE form_key=?", key);
      List<FormFieldVO> fieldList = new ArrayList<>(fields.listFormFields(key));
      fieldList.removeIf(formFields::isDepartmentField);
      List<Map<String, Object>> columns =
          columnConfig.resolve(key, config == null ? null : config.get("columnConfig"), fieldList);
      List<String> keys = columnConfig.visibleFormKeys(columns);
      visibleKeys.put(key, keys);
      fieldCache.put(key, fieldList);
    }
    Map<String, Map<String, Object>> answers = new LinkedHashMap<>();
    List<String> ids = new ArrayList<>();
    for (Map<String, Object> row : rows) ids.add(String.valueOf(row.get("id")));
    answers = exportAnswers(ids);
    for (Map<String, Object> row : rows) {
      String key = String.valueOf(row.get("formKey"));
      Map<String, Object> answer = answers.get(String.valueOf(row.get("id")));
      Map<String, Object> original =
          answer == null ? new LinkedHashMap<>() : answer.get("originalData") == null
              ? new LinkedHashMap<>()
              : (Map<String, Object>) answer.get("originalData");
      Map<String, String> values = new LinkedHashMap<>();
      for (String fieldKey : visibleKeys.getOrDefault(key, new ArrayList<>())) {
        FormFieldVO field = field(fieldCache.getOrDefault(key, new ArrayList<>()), fieldKey);
        if (field != null) values.put(fieldKey, formFields.displayValue(field, original));
      }
      row.put("fieldValues", values);
      row.put("overview", formFields.overview(fieldCache.getOrDefault(key, new ArrayList<>()), original));
    }
  }

  /** 给公示等非需求主键列表补充内容摘要，按 demandId 批量读取答卷。 */
  private void applyOverviews(List<Map<String, Object>> rows, String demandIdKey) {
    if (rows == null || rows.isEmpty()) return;
    Map<String, List<FormFieldVO>> fieldCache = new LinkedHashMap<>();
    List<String> ids = new ArrayList<>();
    for (Map<String, Object> row : rows) {
      ids.add(String.valueOf(row.get(demandIdKey)));
      String key = String.valueOf(row.get("formKey"));
      if (!fieldCache.containsKey(key)) {
        List<FormFieldVO> fieldList = new ArrayList<>(fields.listFormFields(key));
        fieldList.removeIf(formFields::isDepartmentField);
        fieldCache.put(key, fieldList);
      }
    }
    Map<String, Map<String, Object>> answers = exportAnswers(ids);
    for (Map<String, Object> row : rows) {
      Map<String, Object> answer = answers.get(String.valueOf(row.get(demandIdKey)));
      Map<String, Object> original =
          answer == null ? new LinkedHashMap<>() : answer.get("originalData") == null
              ? new LinkedHashMap<>()
              : (Map<String, Object>) answer.get("originalData");
      row.put(
          "overview",
          formFields.overview(
              fieldCache.getOrDefault(String.valueOf(row.get("formKey")), new ArrayList<>()),
              original));
    }
  }

  private FormFieldVO field(List<FormFieldVO> fields, String key) {
    if (fields == null) return null;
    for (FormFieldVO field : fields) if (key.equals(String.valueOf(field.getValue()))) return field;
    return null;
  }
  /** 导出时批量读取原表单答案与部门快照，避免列表接口返回原始答案。 */
  public Map<String, Map<String, Object>> exportAnswers(List<String> demandIds) {
    Map<String, Map<String, Object>> result = new LinkedHashMap<>();
    if (demandIds == null || demandIds.isEmpty()) return result;
    List<String> ids = new ArrayList<>(new LinkedHashSet<>(demandIds));
    for (int start = 0; start < ids.size(); start += 500) {
      List<String> chunk = ids.subList(start, Math.min(ids.size(), start + 500));
      StringBuilder sql =
          new StringBuilder(
              "SELECT d.id,d.department,d.anonymous,x.original_data FROM rm_demand d "
                  + "LEFT JOIN fm_user_form_data x ON x.id=CAST(d.data_id AS DECIMAL(20,0)) WHERE d.id IN (");
      List<Object> args = new ArrayList<>();
      for (int i = 0; i < chunk.size(); i++) {
        if (i > 0) sql.append(',');
        sql.append('?');
        args.add(chunk.get(i));
      }
      sql.append(") AND d.deleted_at IS NULL");
      for (Map<String, Object> row : store.rows(sql.toString(), args.toArray())) {
        Map<String, Object> original;
        try {
          original = store.json(row.get("originalData"));
        } catch (Exception error) {
          log.warn("导出答案解析失败 demandId={}", row.get("id"));
          original = new LinkedHashMap<>();
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("originalData", original);
        data.put(
            "department",
            formFields.resolve(row.get("department"), original, flag(row.get("anonymous"))));
        result.put(String.valueOf(row.get("id")), data);
      }
    }
    return result;
  }
  /** 导出使用的表单字段元数据。 */
  public List<FormFieldVO> formFields(String formKey) {
    return fields.listFormFields(formKey);
  }
  /** 列表与导出共用的查询条件。 */
  private Query query(
      Long userId,
      String scope,
      String status,
      String keyword,
      String decision,
      String progress,
      String formKey,
      String handlerId,
      String submitStart,
      String submitEnd,
      String dueStatus,
      String view) {
    return query(
        userId,
        scope,
        status,
        keyword,
        decision,
        progress,
        formKey,
        handlerId,
        submitStart,
        submitEnd,
        dueStatus,
        view,
        Collections.emptyMap());
  }
  /** 列表与导出共用的查询条件，追加列筛选（提交人/经办人/部门/编号/回复/创建时间等）。 */
  private Query query(
      Long userId,
      String scope,
      String status,
      String keyword,
      String decision,
      String progress,
      String formKey,
      String handlerId,
      String submitStart,
      String submitEnd,
      String dueStatus,
      String view,
      Map<String, String> filters) {
    List<Object> args = new ArrayList<>();
    StringBuilder where = new StringBuilder(" WHERE f.is_deleted=FALSE AND d.deleted_at IS NULL ");
    if ("managed".equals(scope)) access.requireManagedLedger(userId);
    else if ("ledger".equals(scope)) access.requireLedger(userId);
    boolean global = access.globalAdmin(userId);
    DemandGrants grants = access.effectiveGrants(userId);
    DemandScope.apply(scope, view, userId, global, grants, where, args);
    if ("closed".equals(status)) {
      where.append(
          " AND (d.progress='COMPLETED' OR d.decision='REJECTED' OR d.approval_status='REJECTED')");
    } else if ("open".equals(status)) {
      where.append(
          " AND d.progress<>'COMPLETED' AND d.decision<>'REJECTED' AND d.approval_status<>'REJECTED'");
    }
    if (keyword != null && !keyword.isEmpty()) {
      where.append(" AND (d.title LIKE ? OR d.request_no LIKE ? OR f.name LIKE ?)");
      for (int i = 0; i < 3; i++) args.add("%" + keyword + "%");
    }
    if (decision != null && !decision.isEmpty()) {
      if ("APPROVAL_REJECTED".equals(decision)) {
        where.append(" AND d.approval_status='REJECTED'");
      } else {
        where.append(" AND d.decision=?");
        args.add(decision);
        // 审批驳回的需求显示“已驳回”，不再计入待评估筛选。
        if ("PENDING".equals(decision)) where.append(" AND d.approval_status<>'REJECTED'");
      }
    }
    for (String[] filter :
        new String[][] {
          {"d.progress", progress},
          {"d.form_key", formKey},
          {"d.handler_id", handlerId}
        }) {
      if (filter[1] != null && !filter[1].isEmpty()) {
        where.append(" AND ").append(filter[0]).append("=?");
        args.add(filter[1]);
      }
    }
    if (submitStart != null && !submitStart.isEmpty()) {
      where.append(" AND d.create_time>=?");
      args.add(submitStart + " 00:00:00");
    }
    if (submitEnd != null && !submitEnd.isEmpty()) {
      where.append(" AND d.create_time<=?");
      args.add(submitEnd + " 23:59:59");
    }
    // 处理时限仅对经办/管理侧可用：必须选定收集单且当前账号对该单具备经办或管理权限，
    // 否则忽略筛选，避免填报者或只读查看者通过行数探测时限状态。
    if (formKey != null && !formKey.isEmpty() && access.table(formKey, userId))
      appendDueStatus(where, dueStatus);
    appendExtraFilters(where, args, filters);
    return new Query(where.toString(), args);
  }
  /** 列筛选：提交人、经办人、部门、需求编号、回复状态/时间、提报时间范围；空值忽略。 */
  private void appendExtraFilters(
      StringBuilder where, List<Object> args, Map<String, String> filters) {
    if (filters == null || filters.isEmpty()) return;
    String submitter = filterText(filters.get("submitter"));
    if (!submitter.isEmpty()) {
      where.append(" AND d.submitter_name LIKE ?");
      args.add(likeContains(submitter));
    }
    String handler = filterText(filters.get("handler"));
    if (!handler.isEmpty()) {
      where.append(
          " AND EXISTS(SELECT 1 FROM ac_user hu WHERE hu.id=d.handler_id AND hu.name LIKE ?)");
      args.add(likeContains(handler));
    }
    String department = filterText(filters.get("department"));
    if (!department.isEmpty()) {
      where.append(" AND d.department LIKE ?");
      args.add(likeContains(department));
    }
    String requestNo = filterText(filters.get("requestNo"));
    if (!requestNo.isEmpty()) {
      where.append(" AND d.request_no LIKE ?");
      args.add(likeContains(requestNo));
    }
    String replyStatus = filterText(filters.get("replyStatus")).toUpperCase(Locale.ROOT);
    if ("REPLIED".equals(replyStatus)) {
      where.append(
          " AND EXISTS(SELECT 1 FROM rm_demand_message m WHERE m.demand_id=d.id AND m.kind='REPLY')");
    } else if ("UNREPLIED".equals(replyStatus)) {
      where.append(
          " AND NOT EXISTS(SELECT 1 FROM rm_demand_message m WHERE m.demand_id=d.id AND m.kind='REPLY')");
    }
    String replyStart = filterText(filters.get("replyStart"));
    if (!replyStart.isEmpty()) {
      where.append(
          " AND (SELECT MAX(m.create_time) FROM rm_demand_message m WHERE m.demand_id=d.id AND m.kind='REPLY') >= ?");
      args.add(replyStart + " 00:00:00");
    }
    String replyEnd = filterText(filters.get("replyEnd"));
    if (!replyEnd.isEmpty()) {
      where.append(
          " AND (SELECT MAX(m.create_time) FROM rm_demand_message m WHERE m.demand_id=d.id AND m.kind='REPLY') <= ?");
      args.add(replyEnd + " 23:59:59");
    }
    String createStart = filterText(filters.get("createStart"));
    if (!createStart.isEmpty()) {
      where.append(" AND d.create_time>=?");
      args.add(createStart + " 00:00:00");
    }
    String createEnd = filterText(filters.get("createEnd"));
    if (!createEnd.isEmpty()) {
      where.append(" AND d.create_time<=?");
      args.add(createEnd + " 23:59:59");
    }
  }
  private static String filterText(String value) {
    return value == null ? "" : value.trim();
  }
  /** LIKE 包含匹配，转义用户输入中的通配符。 */
  private static String likeContains(String value) {
    String escaped =
        value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    return "%" + escaped + "%";
  }
  /**
   * 表单题目列筛选：只接受当前收集单的非部门题目，最多 10 项； 在当前权限与既有筛选命中的候选行上按显示值判定，命中 id 追加 IN 条件。
   */
  private Query applyFieldFilters(Query base, String formKey, String fieldFilters) {
    String key = formKey == null ? "" : formKey.trim();
    String raw = fieldFilters == null ? "" : fieldFilters.trim();
    if (key.isEmpty() || raw.isEmpty()) return base;
    Map<String, Object> parsed;
    try {
      parsed = store.json(raw);
    } catch (Exception error) {
      return base;
    }
    if (parsed == null || parsed.isEmpty()) return base;
    Map<String, String> selected = new LinkedHashMap<>();
    for (Map.Entry<String, Object> entry : parsed.entrySet()) {
      String fieldKey = filterText(entry.getKey());
      String value = entry.getValue() == null ? "" : String.valueOf(entry.getValue()).trim();
      if (!fieldKey.isEmpty() && !value.isEmpty()) selected.put(fieldKey, value);
    }
    if (selected.isEmpty()) return base;
    if (selected.size() > 10) throw new BaseException("筛选条件过多");
    List<FormFieldVO> fieldList = new ArrayList<>(fields.listFormFields(key));
    fieldList.removeIf(formFields::isDepartmentField);
    Map<String, FormFieldVO> byKey = new LinkedHashMap<>();
    for (FormFieldVO field : fieldList) byKey.put(String.valueOf(field.getValue()), field);
    Map<FormFieldVO, String> active = new LinkedHashMap<>();
    for (Map.Entry<String, String> entry : selected.entrySet()) {
      FormFieldVO field = byKey.get(entry.getKey());
      if (field == null) continue;
      String value = entry.getValue();
      if (value.length() > 100) value = value.substring(0, 100);
      active.put(field, value);
    }
    if (active.isEmpty()) return base;
    List<Map<String, Object>> candidates =
        store.rows(
            "SELECT d.id,x.original_data"
                + FROM
                + " LEFT JOIN fm_user_form_data x ON x.id=CAST(d.data_id AS DECIMAL(20,0))"
                + base.where,
            base.args.toArray());
    List<Object> matched = new ArrayList<>();
    for (Map<String, Object> row : candidates) {
      Map<String, Object> original;
      try {
        original = store.json(row.get("originalData"));
      } catch (Exception error) {
        original = new LinkedHashMap<>();
      }
      if (matchesFieldFilters(active, original)) matched.add(String.valueOf(row.get("id")));
    }
    List<Object> args = new ArrayList<>(base.args);
    StringBuilder where = new StringBuilder(base.where);
    if (matched.isEmpty()) {
      where.append(" AND 1=0");
    } else {
      where.append(" AND d.id IN (");
      for (int i = 0; i < matched.size(); i++) {
        if (i > 0) where.append(',');
        where.append('?');
        args.add(matched.get(i));
      }
      where.append(')');
    }
    return new Query(where.toString(), args);
  }
  private boolean matchesFieldFilters(
      Map<FormFieldVO, String> active, Map<String, Object> original) {
    for (Map.Entry<FormFieldVO, String> entry : active.entrySet()) {
      FormFieldVO field = entry.getKey();
      String expected = entry.getValue();
      String display = formFields.displayValue(field, original);
      if (display == null || display.trim().isEmpty()) return false;
      display = display.trim();
      if (isChoiceField(field)) {
        if (!matchesChoice(display, expected, field)) return false;
      } else if (!display.toLowerCase(Locale.ROOT).contains(expected.toLowerCase(Locale.ROOT))) {
        return false;
      }
    }
    return true;
  }
  private boolean isChoiceField(FormFieldVO field) {
    String type =
        field == null || field.getType() == null
            ? ""
            : field.getType().trim().toUpperCase(Locale.ROOT);
    return Arrays.asList("SELECT", "RADIO", "CHECKBOX", "IMAGE_SELECT").contains(type);
  }
  /** 选择题按选项匹配：支持选项标签或值，多选答案按“、”分项比较。 */
  private boolean matchesChoice(String display, String expected, FormFieldVO field) {
    Set<String> targets = new LinkedHashSet<>();
    targets.add(expected);
    for (Map<String, String> option : DemandColumnConfig.optionsOf(field)) {
      String value = option.get("value");
      String label = option.get("label");
      if (expected.equals(value) || expected.equals(label)) {
        if (value != null && !value.isEmpty()) targets.add(value);
        if (label != null && !label.isEmpty()) targets.add(label);
      }
    }
    if (targets.contains(display)) return true;
    for (String part : display.split("、")) {
      if (targets.contains(part.trim())) return true;
    }
    return false;
  }
  /** 处理时限筛选：只统计仍处于处理中的已分派需求，口径与列表标签一致。 */
  private void appendDueStatus(StringBuilder where, String dueStatus) {
    if (dueStatus == null || dueStatus.trim().isEmpty()) return;
    String mode = dueStatus.trim().toUpperCase(Locale.ROOT);
    if ("NONE".equals(mode)) {
      where.append(" AND d.due_at IS NULL");
      return;
    }
    if (!Arrays.asList("NORMAL", "DUE_SOON", "OVERDUE").contains(mode)) return;
    where.append(
        " AND d.decision='PENDING' AND d.approval_status IN ('NONE','APPROVED')"
            + " AND NOT EXISTS(SELECT 1 FROM rm_demand_form cf WHERE cf.form_key=d.form_key AND cf.collect_only=TRUE)"
            + " AND d.due_at IS NOT NULL");
    if ("OVERDUE".equals(mode)) {
      where.append(" AND d.due_at < CURRENT_TIMESTAMP");
    } else if ("DUE_SOON".equals(mode)) {
      where.append(
          " AND d.due_at >= CURRENT_TIMESTAMP AND d.due_warn_at IS NOT NULL AND d.due_warn_at <= CURRENT_TIMESTAMP");
    } else {
      where.append(
          " AND d.due_at >= CURRENT_TIMESTAMP AND (d.due_warn_at IS NULL OR d.due_warn_at > CURRENT_TIMESTAMP)");
    }
  }
  /** 查询条件与参数。 */
  private static final class Query {
    final String where;
    final List<Object> args;
    Query(String where, List<Object> args) {
      this.where = where;
      this.args = args;
    }
  }
  /** 为每行补充当前账户的处理能力，避免前端逐行判断。 */
  private void decorate(List<Map<String, Object>> rows, Long userId, String scope) {
    if (rows.isEmpty()) return;
    boolean global = access.globalAdmin(userId);
    DemandGrants grants = access.effectiveGrants(userId);
    List<String> approvalIds = new ArrayList<>();
    for (Map<String, Object> row : rows)
      if ("PENDING".equals(String.valueOf(row.get("approvalStatus"))))
        approvalIds.add(String.valueOf(row.get("id")));
    Map<String, Map<String, Object>> approvalSummaries = approval.summaries(approvalIds);
    Map<String, Boolean> handlerCache = new HashMap<>();
    Map<String, Set<Long>> managerCache = new HashMap<>();
    for (Map<String, Object> row : rows) {
      String key = String.valueOf(row.get("formKey"));
      boolean collectOnly = flag(row.get("collectOnly"));
      boolean manage = global || grants.canManage(key);
      boolean staff = global || grants.canHandle(key) || manage;
      Long submitterKey = number(row.get("submitterId"));
      boolean ownSubmitter =
          userId != null && userId.equals(submitterKey) && !flag(row.get("anonymous"));
      row.remove("submitterId");
      boolean urgedToday = isToday(row.get("urgedAt"));
      String urgeTarget =
          resolveUrgeTarget(row, key, userId, manage, ownSubmitter, handlerCache, managerCache);
      row.put("collectOnly", collectOnly);
      if (collectOnly && ("mine".equals(scope) || !staff)) row.put("unread", false);
      row.put("canHandle", !collectOnly && grants.canHandle(key));
      row.put("canManage", manage);
      boolean extensionPending =
          !collectOnly
              && "PENDING".equals(String.valueOf(row.get("extensionStatus")))
              && "PENDING".equals(String.valueOf(row.get("decision")));
      row.put("extensionPending", extensionPending);
      row.put("dueStatus", dueStatusOf(row, collectOnly));
      if (!staff) {
        // 处理时限与延期属于经办侧管理信息，不向填报者列表暴露。
        for (String field :
            new String[] {
              "dueAt",
              "dueWarnAt",
              "dueStatus",
              "extensionStatus",
              "extensionPending",
              "extensionDueAt",
              "urgeCount",
              "urgedAt",
              "handleDays",
              "dueWarnHours"
            })
          row.remove(field);
      }
      row.put("canUrge", urgeTarget != null);
      row.put("urgeTarget", urgeTarget);
      row.put("urgedToday", urgedToday);
      row.put("followupPending", !collectOnly && row.remove("followupAt") != null);
      Map<String, Object> summary = approvalSummaries.get(String.valueOf(row.get("id")));
      if (summary != null) row.putAll(summary);
      Object archived = row.remove("publicationArchivedAt");
      Object deleted = row.remove("publicationDeletedAt");
      row.put(
          "publicationPublished",
          !collectOnly
              && flag(row.get("publicationPublished"))
              && archived == null
              && deleted == null);
      row.put("publicationArchived", !collectOnly && archived != null && deleted == null);
      row.put("publicationDeleted", !collectOnly && deleted != null);
      boolean anonymous = flag(row.get("anonymous"));
      List<String> department =
          formFields.resolve(row.get("department"), null, anonymous);
      row.put(
          "departmentText",
          department == null || department.isEmpty() ? "" : String.join("、", department));
    }
  }
  /** 处理时限状态：只对仍处于处理中的已分派需求计算。 */
  private String dueStatusOf(Map<String, Object> row, boolean collectOnly) {
    if (collectOnly) return "NONE";
    if (!"PENDING".equals(String.valueOf(row.get("decision")))) return "NONE";
    String approval = String.valueOf(row.get("approvalStatus"));
    if (!"NONE".equals(approval) && !"APPROVED".equals(approval)) return "NONE";
    Timestamp due = DemandRounds.timestamp(row.get("dueAt"));
    if (due == null) return "NONE";
    long now = System.currentTimeMillis();
    if (due.getTime() <= now) return "OVERDUE";
    Timestamp warn = DemandRounds.timestamp(row.get("dueWarnAt"));
    return warn != null && warn.getTime() <= now ? "DUE_SOON" : "NORMAL";
  }
  /** 按收集单汇总当前范围的需求数量，供页面先选收集单再下钻。 */
  public List<Map<String, Object>> summary(Long userId, String scope) {
    access.requireEnabled();
    if (userId == null) throw new BaseException("请先登录", 401);
    if ("managed".equals(scope)) access.requireManagedLedger(userId);
    else if ("ledger".equals(scope)) access.requireLedger(userId);
    boolean global = access.globalAdmin(userId);
    DemandGrants grants = access.effectiveGrants(userId);
    List<Object> args = new ArrayList<>();
    StringBuilder where = new StringBuilder(" WHERE f.is_deleted=FALSE AND d.deleted_at IS NULL ");
    DemandScope.apply(scope, userId, global, grants, where, args);
    List<Object> selectArgs = new ArrayList<>();
    String pendingExpression;
    if ("pending".equals(scope) || "approval".equals(scope)) pendingExpression = "COUNT(*)";
    else if ("involved".equals(scope)) {
      // 与角标同口径：经办/管理范围内的待办，加上当前待我审批的需求。
      StringBuilder condition = new StringBuilder("(");
      DemandScope.pendingCondition(condition, selectArgs, userId, grants, global);
      condition.append(" OR ");
      DemandScope.approvalPending(condition, selectArgs, userId);
      condition.append(')');
      pendingExpression = "SUM(CASE WHEN " + condition + " THEN 1 ELSE 0 END)";
    } else if ("mine".equals(scope))
      pendingExpression =
          "SUM(CASE WHEN d.approval_status='REJECTED' THEN 0 WHEN (c.collect_only IS NULL OR c.collect_only=FALSE) AND d.decision<>'REJECTED' AND d.progress<>'COMPLETED' THEN 1 ELSE 0 END)";
    else
      pendingExpression =
          "SUM(CASE WHEN d.approval_status='REJECTED' THEN 0 WHEN c.collect_only=TRUE THEN CASE WHEN d.public_version>COALESCE(r.seen_version,1) THEN 1 ELSE 0 END ELSE CASE WHEN (d.decision<>'REJECTED' AND d.progress<>'COMPLETED') OR d.followup_at IS NOT NULL THEN 1 ELSE 0 END END)";
    String unreadExpression =
        "approval".equals(scope)
            ? "0"
            : "mine".equals(scope)
                ? "SUM(CASE WHEN d.public_version>COALESCE(r.seen_version,1) THEN 1 ELSE 0 END)"
                : "SUM(CASE WHEN c.collect_only=TRUE THEN CASE WHEN r.seen_version IS NULL OR r.seen_version<d.public_version THEN 1 ELSE 0 END ELSE CASE WHEN d.public_version>COALESCE(r.seen_version,1) THEN 1 ELSE 0 END END)";
    List<Object> rowArgs = new ArrayList<>(selectArgs);
    rowArgs.add(userId);
    rowArgs.addAll(args);
    List<Map<String, Object>> rows =
        store.rows(
            "SELECT d.form_key,f.name AS form_name,COUNT(*) AS total,"
                + unreadExpression
                + " AS unread,"
                + "MAX(CASE WHEN c.collect_only=TRUE THEN 1 ELSE 0 END) AS collect_only,"
                + "MAX(c.handle_days) AS handle_days,"
                + pendingExpression
                + " AS pending,"
                + "MAX(d.update_time) AS last_update"
                + " FROM rm_demand d JOIN fm_user_form f ON f.form_key=d.form_key"
                + " LEFT JOIN rm_demand_form c ON c.form_key=d.form_key"
                + " LEFT JOIN rm_demand_read r ON r.object_type='DEMAND' AND r.object_id=d.id AND r.user_id=?"
                + where
                + " GROUP BY d.form_key,f.name ORDER BY last_update DESC,d.form_key",
            rowArgs.toArray());
    for (Map<String, Object> row : rows) {
      String key = String.valueOf(row.get("formKey"));
      boolean staff = global || grants.canHandle(key) || grants.canManage(key);
      row.put("collectOnly", flag(row.get("collectOnly")));
      row.put("canManage", global || grants.canManage(key));
      row.put("canHandle", staff);
      // 默认处理天数只用于经办/管理侧批量分派预填，不向填报者与只读查看者下发。
      if (!staff) row.remove("handleDays");
    }
    return rows;
  }
  /** 读取需求，查询码、本人身份及总表权限严格隔离。 */
  public Map<String, Object> demand(String demandId, Long userId, String queryCode, boolean lock) {
    access.requireEnabled();
    Map<String, Object> d =
        store.one(
            "SELECT * FROM rm_demand WHERE id=? AND deleted_at IS NULL"
                + (lock ? " FOR UPDATE" : ""),
            demandId);
    if (d == null) throw new BaseException("需求不存在或无权访问", 403);
    String formKey = d.get("formKey").toString();
    boolean visible = access.canView(formKey, d.get("departmentKeys"), userId);
    boolean own = userId != null && userId.equals(number(d.get("submitterId")));
    boolean anonymous = flag(d.get("anonymous")) && matches((String) d.get("queryHash"), queryCode);
    boolean approver = false;
    if (userId != null) {
      approver =
          userId.equals(number(d.get("approvalLeaderId")))
              || store.count(
                      "SELECT COUNT(*) FROM rm_demand_approval_step s "
                          + "JOIN rm_demand_approval_approver a ON a.step_id=s.id "
                          + "WHERE s.demand_id=? AND a.user_id=?",
                      demandId,
                      userId)
                  > 0
              || store.count(
                      "SELECT COUNT(*) FROM rm_demand_approval_step s WHERE s.demand_id=? AND s.acted_by=?",
                      demandId,
                      userId)
                  > 0
              || store.count(
                      "SELECT COUNT(*) FROM rm_demand_approval_step s "
                          + "JOIN rm_demand_dept_leader l ON l.dept_key=s.dept_key "
                          + "JOIN rm_demand dd ON dd.id=s.demand_id "
                          + "WHERE s.demand_id=? AND s.status='PENDING' AND l.user_id=? AND dd.submitter_id<>?",
                      demandId,
                      userId,
                      userId)
                  > 0;
    }
    if (!visible && !own && !anonymous && !approver && !publishedOpen(d, userId))
      throw new BaseException("需求不存在或无权访问", 403);
    return d;
  }
  /** 已发布的「完整工单」公示开放只读访问：收集单未删除且对当前账户可见。 */
  private boolean publishedOpen(Map<String, Object> demand, Long userId) {
    if (userId == null) return false;
    String formKey = String.valueOf(demand.get("formKey"));
    Map<String, Object> form = access.form(formKey);
    if (form == null) return false;
    if (store.count("SELECT COUNT(*) FROM fm_user_form WHERE form_key=? AND is_deleted=FALSE", formKey)
        == 0) return false;
    if (!access.globalAdmin(userId) && !access.visible(form, userId)) return false;
    return store.count(
            "SELECT COUNT(*) FROM rm_demand_publication WHERE demand_id=? AND published=TRUE AND deleted_at IS NULL AND archived_at IS NULL AND mode='FULL'",
            demand.get("id"))
        > 0;
  }
  /** 返回详情，原表单数据只读取一次正本，内部备注与草稿独立过滤。 */
  public Map<String, Object> detail(String demandId, Long userId, String queryCode) {
    Map<String, Object> d = new LinkedHashMap<>(demand(demandId, userId, queryCode, false));
    String formKey = d.get("formKey").toString();
    Map<String, Object> config = access.form(formKey);
    boolean collectOnly = config != null && flag(config.get("collectOnly"));
    d.put("collectOnly", collectOnly);
    // 授权集合只加载一次：总表、管理、经办判断共用，避免详情每次打开重复扫描部门与授权表。
    boolean global = access.globalAdmin(userId);
    DemandGrants grants = access.effectiveGrants(userId);
    boolean staff = global || grants.canHandle(formKey) || grants.canManage(formKey);
    boolean manage = global || grants.canManage(formKey);
    Long submitterId = number(d.get("submitterId"));
    Long handlerId = number(d.get("handlerId"));
    boolean anonymous = flag(d.get("anonymous"));
    boolean ownSubmitter =
        userId != null && userId.equals(submitterId) && !anonymous;
    boolean urgedToday = isToday(d.get("urgedAt"));
    String urgeTarget = resolveUrgeTarget(d, formKey, userId, manage, ownSubmitter, null, null);
    Map<String, Object> raw =
        store.one("SELECT original_data FROM fm_user_form_data WHERE id=?", d.get("dataId"));
    if (raw == null) throw new BaseException("原始需求记录已不存在");
    d.remove("queryHash");
    d.remove("submitterId");
    if (!staff) {
      d.remove("submittedBy");
      d.remove("handlerId");
      d.remove("dataId");
      for (String field :
          new String[] {
            "dueAt",
            "dueWarnAt",
            "dueSetBy",
            "dueSetAt",
            "extensionStatus",
            "extensionDueAt",
            "extensionReason",
            "extensionApplyAt",
            "extensionDecidedBy",
            "extensionDecidedAt",
            "extensionComment",
            "urgeCount",
            "urgedAt"
          })
        d.remove(field);
    } else {
      Long submittedBy = number(d.get("submittedBy"));
      d.put("submittedByName", submittedBy == null ? null : access.name(submittedBy));
    }
    Map<String, Object> original = new LinkedHashMap<>(store.json(raw.get("originalData")));
    original.remove("demandDept");
    original.remove("demandDeptlabel");
    d.put("department", formFields.resolve(d.get("department"), original, anonymous));
    d.put("originalData", original);
    List<FormFieldVO> fieldList = new ArrayList<>(fields.listFormFields(formKey));
    fieldList.removeIf(formFields::isDepartmentField);
    d.put("formFields", fieldList);
    String approvalStatus = String.valueOf(d.getOrDefault("approvalStatus", "NONE"));
    d.put("approvalStatus", approvalStatus);
    List<Map<String, Object>> approvalSteps = approval.steps(demandId);
    d.put("approvalSteps", approvalSteps);
    long approvalStep = number(d.get("approvalStep"));
    d.put("approvalStep", approvalStep);
    List<String> currentApprovers = new ArrayList<>();
    for (Map<String, Object> step : approvalSteps) {
      if (number(step.get("stepNo")) != approvalStep
          || !"PENDING".equals(String.valueOf(step.get("status")))) continue;
      Object value = step.get("approvers");
      if (value instanceof List)
        for (Object item : (List<?>) value)
          if (item instanceof Map)
            currentApprovers.add(String.valueOf(((Map<?, ?>) item).get("name")));
    }
    if (!currentApprovers.isEmpty()) d.put("approvalLeaderName", String.join("、", currentApprovers));
    else {
      Long approvalLeaderId = number(d.get("approvalLeaderId"));
      d.put("approvalLeaderName", approvalLeaderId == null ? null : access.name(approvalLeaderId));
    }
    d.put("canApprove", approval.canApprove(d, userId));
    boolean approvalBlocked = "PENDING".equals(approvalStatus) || "REJECTED".equals(approvalStatus);
    d.put("canViewTable", staff);
    d.put("canManage", manage);
    d.put(
        "canHandle",
        !collectOnly
            && !approvalBlocked
            && (manage
                || (userId != null
                    && userId.equals(number(d.get("handlerId")))
                    && grants.canHandle(formKey))));
    d.put("canAssign", manage && !collectOnly && !approvalBlocked);
    d.put("canPublish", manage && !collectOnly);
    String handlerName = staff && handlerId != null ? access.name(handlerId) : null;
    boolean decisionPending = "PENDING".equals(String.valueOf(d.get("decision")));
    if (staff) {
      d.put("dueStatus", dueStatusOf(d, collectOnly));
      long dueWarnHours = 24;
      if (config != null && config.get("dueWarnHours") != null)
        dueWarnHours = number(config.get("dueWarnHours"));
      d.put("dueWarnHours", dueWarnHours);
      d.put("handleDays", config == null ? null : config.get("handleDays"));
      Long dueSetBy = number(d.get("dueSetBy"));
      d.put("dueSetByName", dueSetBy == null ? null : access.name(dueSetBy));
      Map<String, Object> extension = new LinkedHashMap<>();
      extension.put("status", d.getOrDefault("extensionStatus", "NONE"));
      extension.put("dueAt", d.get("extensionDueAt"));
      extension.put("reason", d.get("extensionReason"));
      extension.put("applyAt", d.get("extensionApplyAt"));
      extension.put("decidedAt", d.get("extensionDecidedAt"));
      extension.put("comment", d.get("extensionComment"));
      Long extensionDecidedBy = number(d.get("extensionDecidedBy"));
      extension.put(
          "decidedByName",
          extensionDecidedBy == null ? null : access.name(extensionDecidedBy));
      d.put("extension", extension);
      d.put(
          "canApplyExtension",
          !collectOnly
              && !approvalBlocked
              && decisionPending
              && userId != null
              && userId.equals(handlerId)
              && d.get("dueAt") != null
              && !"PENDING".equals(String.valueOf(d.get("extensionStatus"))));
      d.put(
          "canDecideExtension",
          manage
              && !collectOnly
              && decisionPending
              && "PENDING".equals(String.valueOf(d.get("extensionStatus"))));
    }
    String messageSql =
        "SELECT id,author_id,author_name,kind,content,create_time FROM rm_demand_message WHERE demand_id=? AND ";
    if (staff)
      d.put(
          "messages",
          store.rows(
              messageSql + "(kind<>'DRAFT' OR author_id=?) ORDER BY create_time,id",
              demandId,
              userId));
    else
      d.put(
          "messages",
          store.rows(
              messageSql + "kind IN ('REPLY','EVENT','FOLLOWUP') ORDER BY create_time,id",
              demandId));
    d.put("canUrge", urgeTarget != null);
    d.put("urgeTarget", urgeTarget);
    d.put("urgedToday", urgedToday);
    boolean collectionActive =
        store.count(
                "SELECT COUNT(*) FROM fm_user_form WHERE form_key=? AND is_deleted=FALSE", formKey)
            > 0;
    d.put(
        "canFollowUp",
        !collectOnly
            && !approvalBlocked
            && userId != null
            && !anonymous
            && userId.equals(submitterId)
            && collectionActive);
    d.put("followupPending", !collectOnly && d.get("followupAt") != null);
    Map<String, Object> publication =
        manage && !collectOnly
            ? store.one("SELECT * FROM rm_demand_publication WHERE demand_id=?", demandId)
            : null;
    if (publication != null) {
      boolean deleted = publication.get("deletedAt") != null;
      boolean archived = publication.get("archivedAt") != null;
      publication.put("archived", archived && !deleted);
      publication.put("deleted", deleted);
    }
    d.put("publication", publication);
    d.put("nextStep", nextStep(d, collectOnly, staff, handlerId, handlerName));
    return d;
  }
  /** 时间线末尾的下一环节提示；处理人员可见姓名与内部待办，填报者/匿名查询只返回脱敏文案。 */
  private Map<String, Object> nextStep(
      Map<String, Object> d, boolean collectOnly, boolean staff, Long handlerId, String handlerName) {
    String approvalStatus = str(d.get("approvalStatus"));
    if (DemandApproval.PENDING.equals(approvalStatus)) {
      String mode = str(d.get("approvalMode"));
      String label;
      String detail;
      if (DemandApproval.HIERARCHY.equals(mode)) {
        long step = number(d.get("approvalStep"));
        if (step <= 0) step = 1;
        Object rawSteps = d.get("approvalSteps");
        List<?> steps = rawSteps instanceof List ? (List<?>) rawSteps : Collections.emptyList();
        long total = steps.isEmpty() ? step : steps.size();
        String dept = null;
        for (Object item : steps) {
          if (!(item instanceof Map)) continue;
          Map<?, ?> map = (Map<?, ?>) item;
          if (number(map.get("stepNo")) == step) {
            dept = str(map.get("deptName"));
            break;
          }
        }
        label = "待第" + step + "/" + total + "级主管审批";
        detail = joinStep(dept, str(d.get("approvalLeaderName")));
      } else {
        label = "待部门主管审批";
        detail = emptyText(str(d.get("approvalLeaderName")));
      }
      return step("APPROVAL", label, detail, "warning", false);
    }
    if (DemandApproval.REJECTED.equals(approvalStatus))
      return step("APPROVAL_REJECTED", "部门主管已驳回，流程结束", null, "danger", true);
    if (collectOnly)
      return step("COLLECT_ONLY", "仅收集信息，无需后续处理", null, "muted", true);
    if (staff && "PENDING".equals(str(d.get("extensionStatus"))))
      return step(
          "EXTENSION",
          "待单据管理员审批延期",
          nextStepHandler(handlerName),
          "warning",
          false);
    if (flag(d.get("followupPending")))
      return step(
          "FOLLOWUP",
          staff ? "待回复填报者追问" : "等待回复追问",
          null,
          "warning",
          false);
    String decision = str(d.get("decision"));
    String progress = str(d.get("progress"));
    if ("REJECTED".equals(decision))
      return step("REJECTED", "不采纳，流程结束", null, "muted", true);
    if ("ACCEPTED".equals(decision) && "COMPLETED".equals(progress)) {
      if (staff
          && !publicationResolved(
              str(d.get("id")), flag(d.get("publicationSkipped"))))
        return step("PUBLISH", "待发布公示或选择不公示", null, "warning", false);
      return step("COMPLETED", "已完成，流程结束", null, "success", true);
    }
    if ("ACCEPTED".equals(decision)) {
      String progressLabel = "IN_PROGRESS".equals(progress) ? "实施中" : "待实施";
      return step(
          "IMPLEMENT",
          staff ? "待经办人推进实施" : "等待实施进展更新",
          staff ? joinStep(nextStepHandler(handlerName), progressLabel) : null,
          "info",
          false);
    }
    if ("DEFERRED".equals(decision))
      return step(
          "DEFERRED",
          staff ? "已暂缓，待经办人后续跟进" : "已暂缓，等待后续处理",
          staff ? nextStepHandler(handlerName) : null,
          "info",
          false);
    if (handlerId == null)
      return step(
          "ASSIGN",
          staff ? "待单据管理员分派经办人" : "等待单据管理员处理",
          null,
          "info",
          false);
    return step(
        "HANDLE",
        staff ? "待经办人处理" : "等待经办人处理",
        staff ? nextStepHandler(handlerName) : null,
        "info",
        false);
  }

  private Map<String, Object> step(
      String key, String label, String detail, String tone, boolean terminal) {
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("key", key);
    item.put("label", label);
    item.put("detail", detail);
    item.put("tone", tone);
    item.put("terminal", terminal);
    return item;
  }

  private static String nextStepHandler(String handlerName) {
    String name = emptyText(handlerName);
    return name == null ? null : "经办人：" + name;
  }

  private static String joinStep(String... parts) {
    StringBuilder text = new StringBuilder();
    for (String part : parts) {
      if (part == null || part.trim().isEmpty()) continue;
      if (text.length() > 0) text.append(" · ");
      text.append(part);
    }
    return text.length() == 0 ? null : text.toString();
  }

  private static String emptyText(String value) {
    return value == null || value.trim().isEmpty() ? null : value.trim();
  }

  /** 处理人员视角的公示待办：已跳过、已归档、已发布均视为已处理；撤回、删除或无记录仍待发布/跳过。 */
  private boolean publicationResolved(String demandId, boolean skipped) {
    if (skipped) return true;
    Map<String, Object> pub =
        store.one(
            "SELECT published,archived_at,deleted_at FROM rm_demand_publication WHERE demand_id=?",
            demandId);
    if (pub == null || pub.get("deletedAt") != null) return false;
    return flag(pub.get("published")) || pub.get("archivedAt") != null;
  }
  /** 单据管理员或全局管理员把需求移入回收站；保留公示、消息、审批、已读、经办历史，原答卷保留。 */
  @Transactional
  public void deleteDemand(String id, Long revision, Long userId) {
    Map<String, Object> d = demand(id, userId, null, true);
    String formKey = d.get("formKey").toString();
    access.requireManage(formKey, userId);
    checkRevision(d, revision);
    int changed =
        store.update(
            "UPDATE rm_demand SET deleted_at=CURRENT_TIMESTAMP,deleted_by=?,revision=revision+1,update_time=CURRENT_TIMESTAMP WHERE id=? AND deleted_at IS NULL AND revision=?",
            userId,
            id,
            revision);
    if (changed == 0) throw new BaseException("需求已更新，请刷新后重试", 409);
    // 回收站期间不发送钉钉待办/提醒；站内通知保留，恢复后重新可见，彻底删除时清理。
    notices.cancelPushForDemand(id);
    log.info("需求移入回收站 id={} formKey={} operator={}", id, formKey, userId);
  }
  /** 需求回收站：全局管理员看全部，其他用户仅看可管理收集单下的已删除需求。 */
  public List<Map<String, Object>> deletedDemands(Long userId) {
    access.requireEnabled();
    if (userId == null) throw new BaseException("请先登录", 401);
    boolean global = access.globalAdmin(userId);
    List<Map<String, Object>> rows =
        store.rows(
            "SELECT d.id,d.form_key,d.request_no,d.title,d.submitter_name,d.department,d.anonymous,d.deleted_at,d.deleted_by,u.name AS deleted_by_name,f.name AS form_name"
                + " FROM rm_demand d JOIN fm_user_form f ON f.form_key=d.form_key AND f.is_deleted=FALSE"
                + " LEFT JOIN ac_user u ON u.id=d.deleted_by"
                + " WHERE d.deleted_at IS NOT NULL ORDER BY d.deleted_at DESC,d.id DESC");
    if (!global)
      rows.removeIf(row -> !access.manage(String.valueOf(row.get("formKey")), userId));
    for (Map<String, Object> row : rows) {
      List<String> department =
          formFields.resolve(row.get("department"), null, flag(row.get("anonymous")));
      row.put(
          "departmentText",
          department == null || department.isEmpty() ? "" : String.join("、", department));
      row.remove("department");
      row.remove("anonymous");
      row.put("canRestore", true);
      row.put("canPurge", global);
    }
    return rows;
  }
  /** 需求回收站按收集单汇总：仅统计未删除收集单下的已删除需求，权限与其他用户范围一致。 */
  public List<Map<String, Object>> deletedDemandSummary(Long userId) {
    access.requireEnabled();
    if (userId == null) throw new BaseException("请先登录", 401);
    boolean global = access.globalAdmin(userId);
    List<Map<String, Object>> rows =
        store.rows(
            "SELECT d.form_key,f.name AS form_name,COUNT(*) AS deleted_count,MAX(d.deleted_at) AS last_deleted_at"
                + " FROM rm_demand d JOIN fm_user_form f ON f.form_key=d.form_key AND f.is_deleted=FALSE"
                + " WHERE d.deleted_at IS NOT NULL GROUP BY d.form_key,f.name"
                + " ORDER BY last_deleted_at DESC,d.form_key");
    if (!global)
      rows.removeIf(row -> !access.manage(String.valueOf(row.get("formKey")), userId));
    return rows;
  }
  /** 需求回收站明细：按收集单分页查询已删除需求，支持台账同口径筛选。 */
  public Map<String, Object> deletedDemandPage(
      Long userId,
      String formKey,
      String keyword,
      String decision,
      String progress,
      String deletedStart,
      String deletedEnd,
      int page,
      int size) {
    return deletedDemandPage(
        userId,
        formKey,
        keyword,
        decision,
        progress,
        deletedStart,
        deletedEnd,
        Collections.emptyMap(),
        page,
        size);
  }
  /** 需求回收站明细：支持提交人、经办人、提报时间、回复等扩展列筛选。 */
  public Map<String, Object> deletedDemandPage(
      Long userId,
      String formKey,
      String keyword,
      String decision,
      String progress,
      String deletedStart,
      String deletedEnd,
      Map<String, String> filters,
      int page,
      int size) {
    access.requireEnabled();
    if (userId == null) throw new BaseException("请先登录", 401);
    String key = formKey == null ? "" : formKey.trim();
    if (key.isEmpty()) throw new BaseException("请选择收集单", 400);
    access.requireManage(key, userId);
    Map<String, Object> form = store.one("SELECT is_deleted FROM fm_user_form WHERE form_key=?", key);
    if (form == null) throw new BaseException("收集单不存在", 404);
    if (flag(form.get("isDeleted")))
      throw new BaseException("所属收集单已删除，请先恢复收集单", 409);
    boolean global = access.globalAdmin(userId);
    List<Object> args = new ArrayList<>();
    StringBuilder where =
        new StringBuilder(" WHERE f.is_deleted=FALSE AND d.deleted_at IS NOT NULL AND d.form_key=?");
    args.add(key);
    if (keyword != null && !keyword.trim().isEmpty()) {
      where.append(" AND (d.title LIKE ? OR d.request_no LIKE ?)");
      String like = "%" + keyword.trim() + "%";
      args.add(like);
      args.add(like);
    }
    if (decision != null && !decision.isEmpty()) {
      if ("APPROVAL_REJECTED".equals(decision)) {
        where.append(" AND d.approval_status='REJECTED'");
      } else {
        where.append(" AND d.decision=?");
        args.add(decision);
        // 审批驳回的需求显示“已驳回”，不再计入待评估筛选。
        if ("PENDING".equals(decision)) where.append(" AND d.approval_status<>'REJECTED'");
      }
    }
    if (progress != null && !progress.isEmpty()) {
      where.append(" AND d.progress=?");
      args.add(progress);
    }
    if (deletedStart != null && !deletedStart.isEmpty()) {
      where.append(" AND d.deleted_at>=?");
      args.add(deletedStart + " 00:00:00");
    }
    if (deletedEnd != null && !deletedEnd.isEmpty()) {
      where.append(" AND d.deleted_at<=?");
      args.add(deletedEnd + " 23:59:59");
    }
    appendExtraFilters(where, args, filters);
    String from =
        " FROM rm_demand d JOIN fm_user_form f ON f.form_key=d.form_key"
            + " LEFT JOIN rm_demand_form c ON c.form_key=d.form_key"
            + " LEFT JOIN ac_user h ON h.id=d.handler_id"
            + " LEFT JOIN ac_user u ON u.id=d.deleted_by";
    long total = store.count("SELECT COUNT(*)" + from + where, args.toArray());
    int limit = Math.min(100, Math.max(1, size));
    int current = Math.max(1, page);
    long offset = (long) (current - 1) * limit;
    List<Object> rowArgs = new ArrayList<>(args);
    rowArgs.add(limit);
    rowArgs.add(offset);
    List<Map<String, Object>> rows =
        store.rows(
            "SELECT d.id,d.form_key,d.request_no,d.title,d.submitter_name,d.department,d.anonymous,d.handler_id,h.name AS handler_name,d.decision,d.progress,d.approval_status,d.create_time,d.update_time,d.deleted_at,d.deleted_by,u.name AS deleted_by_name,f.name AS form_name,c.collect_only,"
                + "(SELECT MAX(m.create_time) FROM rm_demand_message m WHERE m.demand_id=d.id AND m.kind='REPLY') AS reply_time"
                + from
                + where
                + " ORDER BY d.deleted_at DESC,d.id DESC LIMIT ? OFFSET ?",
            rowArgs.toArray());
    for (Map<String, Object> row : rows) {
      List<String> department =
          formFields.resolve(row.get("department"), null, flag(row.get("anonymous")));
      row.put(
          "departmentText",
          department == null || department.isEmpty() ? "" : String.join("、", department));
      row.remove("department");
      row.remove("anonymous");
      row.put("collectOnly", flag(row.get("collectOnly")));
      row.put("canRestore", true);
      row.put("canPurge", global);
    }
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("rows", rows);
    result.put("total", total);
    return result;
  }
  /** 从回收站恢复需求：需所属收集单未删除且当前用户可管理该收集单。 */
  @Transactional
  public void restoreDemand(String id, Long userId) {
    access.requireEnabled();
    if (userId == null) throw new BaseException("请先登录", 401);
    Map<String, Object> d =
        store.one(
            "SELECT d.id,d.form_key,d.deleted_at,f.is_deleted AS form_deleted"
                + " FROM rm_demand d JOIN fm_user_form f ON f.form_key=d.form_key WHERE d.id=? FOR UPDATE",
            id);
    if (d == null) throw new BaseException("需求不存在", 404);
    String formKey = d.get("formKey").toString();
    access.requireManage(formKey, userId);
    if (d.get("deletedAt") == null) throw new BaseException("需求不在回收站", 409);
    if (flag(d.get("formDeleted")))
      throw new BaseException("所属收集单已删除，请先恢复收集单", 409);
    store.update(
        "UPDATE rm_demand SET deleted_at=NULL,deleted_by=NULL,revision=revision+1,update_time=CURRENT_TIMESTAMP WHERE id=?",
        id);
    message(id, userId, "EVENT", "从回收站恢复需求");
    log.info("恢复需求 id={} formKey={} operator={}", id, formKey, userId);
  }
  /** 彻底删除仅全局管理员可执行，且仅限回收站中的需求；清理关联记录但保留原答卷。 */
  @Transactional
  public void purgeDemand(String id, Long userId) {
    access.requireGlobalAdmin(userId);
    Map<String, Object> d =
        store.one("SELECT id,form_key,deleted_at FROM rm_demand WHERE id=? FOR UPDATE", id);
    if (d == null) throw new BaseException("需求不存在", 404);
    if (d.get("deletedAt") == null)
      throw new BaseException("仅回收站中的需求可以彻底删除", 409);
    String formKey = d.get("formKey").toString();
    // 统一锁顺序：先需求，后公示。
    store.rows("SELECT id FROM rm_demand_publication WHERE demand_id=? FOR UPDATE", id);
    store.update(
        "DELETE FROM rm_demand_approval_approver WHERE step_id IN (SELECT id FROM rm_demand_approval_step WHERE demand_id=?)",
        id);
    store.update("DELETE FROM rm_demand_approval_step WHERE demand_id=?", id);
    store.update(
        "DELETE FROM rm_demand_read WHERE object_type='PUBLICATION' AND object_id IN (SELECT id FROM rm_demand_publication WHERE demand_id=?)",
        id);
    store.update("DELETE FROM rm_demand_publication WHERE demand_id=?", id);
    store.update("DELETE FROM rm_demand_message WHERE demand_id=?", id);
    store.update("DELETE FROM rm_demand_handler_history WHERE demand_id=?", id);
    store.update("DELETE FROM rm_demand_read WHERE object_type='DEMAND' AND object_id=?", id);
    notices.deleteForDemand(id);
    store.update("DELETE FROM rm_demand WHERE id=?", id);
    log.info("彻底删除需求 id={} formKey={} operator={}", id, formKey, userId);
  }
  /** 兼容旧调用：不设置处理时限。自身也标注事务，避免类内自调用绕过代理。 */
  @Transactional
  public void assign(String id, Long handlerId, long revision, Long userId) {
    assign(id, handlerId, null, revision, userId);
  }
  /** 单据管理员或全局管理员分派给已授权经办人，可同时指定处理时限。 */
  @Transactional
  public void assign(String id, Long handlerId, Object dueAtRaw, long revision, Long userId) {
    Map<String, Object> d = demand(id, userId, null, true);
    String formKey = d.get("formKey").toString();
    access.requireManage(formKey, userId);
    requireWorkflow(formKey);
    approval.requireApproved(d);
    checkRevision(d, revision);
    Long previous = number(d.get("handlerId"));
    if (handlerId == null && previous == null)
      throw new BaseException("请选择经办人后再分派", 409);
    if (handlerId != null && !access.handler(formKey, handlerId))
      throw new BaseException("请选择该收集单已授权的经办人");
    Timestamp dueAt = handlerId == null ? null : futureDue(dueAtRaw);
    Timestamp dueWarnAt = dueAt == null ? null : warnAt(formKey, dueAt);
    store.update(
        "UPDATE rm_demand SET handler_id=?,due_at=?,due_warn_at=?,due_set_by=?,due_set_at=?,"
            + "extension_status='NONE',extension_due_at=NULL,extension_reason=NULL,extension_apply_at=NULL,"
            + "extension_decided_by=NULL,extension_decided_at=NULL,extension_comment=NULL,"
            + "revision=revision+1,public_version=public_version+1,update_time=CURRENT_TIMESTAMP WHERE id=?",
        handlerId,
        dueAt,
        dueWarnAt,
        dueAt == null ? null : userId,
        dueAt == null ? null : new Timestamp(System.currentTimeMillis()),
        id);
    if (handlerId != null && !handlerId.equals(previous))
      store.update(
          "INSERT INTO rm_demand_handler_history(demand_id,handler_id,assigned_by,assigned_at)"
              + " VALUES(?,?,?,CURRENT_TIMESTAMP)",
          id,
          handlerId,
          userId);
    String text =
        handlerId == null
            ? "取消经办分派"
            : "分派经办人："
                + access.name(handlerId)
                + (dueAt == null ? "" : "，处理时限：" + timeText(dueAt));
    message(id, userId, "AUDIT", text);
    if (handlerId != null && !handlerId.equals(previous))
      notices.assign(d, handlerId, userId, dueAt);
  }
  /** 提交人或单据管理员催办；每条需求每天只允许催办一次。 */
  @Transactional
  public void urge(String id, String note, Long userId) {
    if (userId == null) throw new BaseException("请先登录", 401);
    Map<String, Object> d = demand(id, userId, null, true);
    String formKey = d.get("formKey").toString();
    requireWorkflow(formKey);
    boolean manage = access.manage(formKey, userId);
    boolean own =
        !flag(d.get("anonymous")) && userId.equals(number(d.get("submitterId")));
    if (!manage && !own) throw new BaseException("仅提交人或单据管理员可催办", 403);
    if (closedDemand(d)) throw new BaseException("该需求已办结，无需催办", 409);
    Long handlerId = number(d.get("handlerId"));
    boolean handlerOk = handlerUsable(formKey, handlerId);
    boolean targetManager;
    if (own) {
      targetManager =
          DemandApproval.PENDING.equals(str(d.get("approvalStatus")))
              || handlerId == null
              || !handlerOk;
      if (targetManager && !hasUrgeManager(formKey, userId, null))
        throw new BaseException("该收集单暂无可接收催办的单据管理员", 409);
    } else {
      approval.requireApproved(d);
      if (handlerId == null) throw new BaseException("该需求尚未分派经办人", 409);
      if (!handlerOk)
        throw new BaseException("经办人账号已停用或已失去经办权限，请重新分派", 409);
      if (!"PENDING".equals(str(d.get("decision"))))
        throw new BaseException("该需求已发布处理结果，无需催办", 409);
      targetManager = false;
    }
    if (isToday(d.get("urgedAt")))
      throw new BaseException("今日已催办该需求，请明天再试", 409);
    store.update(
        "UPDATE rm_demand SET urge_count=urge_count+1,urged_at=CURRENT_TIMESTAMP,update_time=CURRENT_TIMESTAMP WHERE id=?",
        id);
    String extra = note == null ? "" : note.trim();
    message(
        id,
        userId,
        "AUDIT",
        (targetManager ? "催办单据管理员" : "催办经办人：" + access.name(handlerId))
            + (extra.isEmpty() ? "" : "，附言：" + clip(extra, 500)));
    boolean sent =
        targetManager
            ? notices.urgeManagers(d, userId, extra)
            : notices.urge(d, handlerId, userId, extra);
    if (!sent) throw new BaseException("催办通知发送失败，请稍后重试", 500);
  }

  /** 不采纳、已完成或审批驳回视为办结，不再允许催办。 */
  private boolean closedDemand(Map<String, Object> d) {
    if (DemandApproval.REJECTED.equals(str(d.get("approvalStatus")))) return true;
    String decision = str(d.get("decision"));
    if ("REJECTED".equals(decision)) return true;
    return "ACCEPTED".equals(decision) && "COMPLETED".equals(str(d.get("progress")));
  }

  /** 解析催办目标：提交人本人按状态提醒经办人或单据管理员；单据管理员保持原有经办催办口径。 */
  private String resolveUrgeTarget(
      Map<String, Object> d,
      String formKey,
      Long userId,
      boolean manage,
      boolean ownSubmitter,
      Map<String, Boolean> handlerCache,
      Map<String, Set<Long>> managerCache) {
    if (userId == null || flag(d.get("collectOnly")) || closedDemand(d)) return null;
    Long handlerId = number(d.get("handlerId"));
    boolean handlerOk = handlerUsable(formKey, handlerId, handlerCache);
    if (ownSubmitter) {
      boolean toManager =
          DemandApproval.PENDING.equals(str(d.get("approvalStatus")))
              || handlerId == null
              || !handlerOk;
      if (toManager) return hasUrgeManager(formKey, userId, managerCache) ? "MANAGER" : null;
      return "HANDLER";
    }
    if (manage) {
      boolean approvalBlocked =
          DemandApproval.PENDING.equals(str(d.get("approvalStatus")))
              || DemandApproval.REJECTED.equals(str(d.get("approvalStatus")));
      boolean decisionPending = "PENDING".equals(str(d.get("decision")));
      if (!approvalBlocked && decisionPending && handlerOk) return "HANDLER";
    }
    return null;
  }

  /** 催办自然日判断：同一需求全局每天只允许催办一次，按业务时区计算。 */
  private boolean isToday(Object value) {
    Timestamp ts = DemandRounds.timestamp(value);
    if (ts == null) return false;
    ZoneId zone = ZoneId.of("Asia/Shanghai");
    try {
      String configured = properties == null ? null : properties.getZone();
      if (configured != null && !configured.trim().isEmpty())
        zone = ZoneId.of(configured.trim());
    } catch (Exception ignored) {
      zone = ZoneId.of("Asia/Shanghai");
    }
    Timestamp start = Timestamp.from(LocalDate.now(zone).atStartOfDay(zone).toInstant());
    return !ts.before(start);
  }

  private boolean hasUrgeManager(
      String formKey, Long operator, Map<String, Set<Long>> managerCache) {
    Set<Long> recipients;
    if (managerCache != null) {
      recipients = managerCache.get(formKey);
      if (recipients == null) {
        recipients = notices.urgeManagerRecipients(formKey, operator);
        managerCache.put(formKey, recipients);
      }
    } else {
      recipients = notices.urgeManagerRecipients(formKey, operator);
    }
    return recipients != null && !recipients.isEmpty();
  }

  /** 经办人仍为有效账户且保有本单经办或管理权限。 */
  private boolean handlerUsable(String formKey, Long handlerId) {
    return handlerUsable(formKey, handlerId, null);
  }

  private boolean handlerUsable(
      String formKey, Long handlerId, Map<String, Boolean> cache) {
    if (handlerId == null) return false;
    String cacheKey = formKey + "#" + handlerId;
    if (cache != null && cache.containsKey(cacheKey)) return cache.get(cacheKey);
    boolean usable =
        store.count("SELECT COUNT(*) FROM ac_user WHERE id=? AND deleted=FALSE", handlerId) > 0
            && access.table(formKey, handlerId);
    if (cache != null) cache.put(cacheKey, usable);
    return usable;
  }
  /** 经办人本人申请延期：提交新的处理时限与原因，等待单据管理员审批。 */
  @Transactional
  public void applyExtension(String id, Object dueAtRaw, String reason, Long userId) {
    Map<String, Object> d = demand(id, userId, null, true);
    String formKey = d.get("formKey").toString();
    access.requireHandle(d, userId);
    requireWorkflow(formKey);
    approval.requireApproved(d);
    Long handlerId = number(d.get("handlerId"));
    if (handlerId == null || !handlerId.equals(userId))
      throw new BaseException("仅经办人本人可申请延期", 403);
    Timestamp current = DemandRounds.timestamp(d.get("dueAt"));
    if (current == null) throw new BaseException("该需求尚未设置处理时限", 409);
    if (!"PENDING".equals(String.valueOf(d.get("decision"))))
      throw new BaseException("该需求已发布处理结果，无需延期", 409);
    if ("PENDING".equals(String.valueOf(d.get("extensionStatus"))))
      throw new BaseException("已有待审批的延期申请", 409);
    Timestamp next = futureDue(dueAtRaw);
    if (next == null) throw new BaseException("请填写新的处理时限");
    if (!next.after(current)) throw new BaseException("新处理时限需晚于当前时限");
    String text = reason == null ? "" : reason.trim();
    if (text.isEmpty()) throw new BaseException("请填写延期原因");
    if (text.length() > 2000) throw new BaseException("延期原因不能超过2000字");
    store.update(
        "UPDATE rm_demand SET extension_status='PENDING',extension_due_at=?,extension_reason=?,"
            + "extension_apply_at=CURRENT_TIMESTAMP,extension_decided_by=NULL,extension_decided_at=NULL,"
            + "extension_comment=NULL,revision=revision+1,update_time=CURRENT_TIMESTAMP WHERE id=?",
        next,
        text,
        id);
    message(id, userId, "AUDIT", "申请延期至 " + timeText(next) + "：理由：" + clip(text, 2000));
    notices.extensionRequest(d, handlerId, text, current, next);
  }
  /** 单据管理员审批延期：同意后更新处理时限，驳回保留原时限。 */
  @Transactional
  public void decideExtension(
      String id, boolean approve, String comment, Long revision, Long userId) {
    Map<String, Object> d = demand(id, userId, null, true);
    String formKey = d.get("formKey").toString();
    access.requireManage(formKey, userId);
    requireWorkflow(formKey);
    checkRevision(d, revision);
    if (!"PENDING".equals(String.valueOf(d.get("decision"))))
      throw new BaseException("该需求已发布处理结果，无法审批延期", 409);
    String status = String.valueOf(d.get("extensionStatus"));
    if (!"PENDING".equals(status)) throw new BaseException("没有待审批的延期申请", 409);
    Timestamp next = DemandRounds.timestamp(d.get("extensionDueAt"));
    Timestamp current = DemandRounds.timestamp(d.get("dueAt"));
    if (next == null) throw new BaseException("延期申请缺少新的处理时限", 409);
    String text = comment == null ? "" : comment.trim();
    if (text.length() > 2000) throw new BaseException("审批意见不能超过2000字");
    if (approve) {
      Timestamp warn = warnAt(formKey, next);
      store.update(
          "UPDATE rm_demand SET due_at=?,due_warn_at=?,due_set_by=?,due_set_at=CURRENT_TIMESTAMP,"
              + "extension_status='APPROVED',extension_decided_by=?,extension_decided_at=CURRENT_TIMESTAMP,"
              + "extension_comment=?,revision=revision+1,update_time=CURRENT_TIMESTAMP WHERE id=?",
          next,
          warn,
          userId,
          userId,
          emptyToNull(text),
          id);
      message(id, userId, "AUDIT", "同意延期：处理时限由 " + timeText(current) + " 调整为 " + timeText(next));
    } else {
      store.update(
          "UPDATE rm_demand SET extension_status='REJECTED',extension_decided_by=?,"
              + "extension_decided_at=CURRENT_TIMESTAMP,extension_comment=?,revision=revision+1,"
              + "update_time=CURRENT_TIMESTAMP WHERE id=?",
          userId,
          emptyToNull(text),
          id);
      message(id, userId, "AUDIT", "驳回延期申请，处理时限保持 " + timeText(current));
    }
    notices.extensionResult(
        d,
        handlerUsable(formKey, number(d.get("handlerId"))) ? number(d.get("handlerId")) : null,
        approve,
        approve ? next : current,
        text);
  }
  /** 经办人或单据管理员发布采纳结果及实施进度。 */
  @Transactional
  public void outcome(String id, Map<String, Object> body, Long userId) {
    Map<String, Object> d = demand(id, userId, null, true);
    access.requireHandle(d, userId);
    requireWorkflow(d.get("formKey").toString());
    approval.requireApproved(d);
    checkRevision(d, number(body.get("revision")));
    String decision = String.valueOf(body.get("decision"));
    String progress = String.valueOf(body.get("progress"));
    if (!Arrays.asList("ACCEPTED", "DEFERRED", "REJECTED").contains(decision))
      throw new BaseException("请选择采纳结果（采纳/暂缓/不采纳）");
    String reason = body.get("reason") == null ? "" : body.get("reason").toString().trim();
    String completion =
        body.get("completion") == null ? "" : body.get("completion").toString().trim();
    if (reason.length() > 10000 || completion.length() > 10000)
      throw new BaseException("说明不能超过10000字");
    if (reason.isEmpty()) throw new BaseException("请填写采纳结果说明");
    if ("ACCEPTED".equals(decision)) {
      if (!Arrays.asList("PLANNED", "IN_PROGRESS", "COMPLETED").contains(progress))
        throw new BaseException("请选择实施进度");
      if ("COMPLETED".equals(progress) && completion.isEmpty())
        throw new BaseException("完成时必须填写完成说明");
    } else {
      progress = "NONE";
      completion = "";
    }
    boolean closeExtension = "PENDING".equals(String.valueOf(d.get("extensionStatus")));
    store.update(
        "UPDATE rm_demand SET decision=?,progress=?,reason=?,completion=?,revision=revision+1,public_version=public_version+1,update_time=CURRENT_TIMESTAMP WHERE id=?",
        decision,
        progress,
        reason,
        completion,
        id);
    if (closeExtension) {
      // 发布明确结果后处理结束，未决的延期申请不再有意义，自动关闭并留痕。
      store.update(
          "UPDATE rm_demand SET extension_status='NONE',extension_due_at=NULL,extension_reason=NULL,"
              + "extension_apply_at=NULL,extension_decided_by=NULL,extension_decided_at=NULL,"
              + "extension_comment=NULL WHERE id=?",
          id);
      message(id, userId, "AUDIT", "已发布处理结果，待审批的延期申请自动关闭");
    }
    message(
        id,
        userId,
        "EVENT",
        "更新处理结果："
            + decisionLabel(decision)
            + ("ACCEPTED".equals(decision) ? "，" + progressLabel(progress) : ""));
    notices.result(
        d,
        decisionLabel(decision) + ("ACCEPTED".equals(decision) ? "，" + progressLabel(progress) : ""));
  }
  /** 追加回复、内部备注或本人草稿，经办人或单据管理员均可操作。 */
  @Transactional
  public void reply(String id, String kind, String content, Long userId) {
    Map<String, Object> d = demand(id, userId, null, true);
    access.requireHandle(d, userId);
    requireWorkflow(d.get("formKey").toString());
    approval.requireApproved(d);
    if (!Arrays.asList("REPLY", "NOTE", "DRAFT").contains(kind)) throw new BaseException("回复类型无效");
    content = text(content, 10000);
    if ("DRAFT".equals(kind))
      store.update(
          "DELETE FROM rm_demand_message WHERE demand_id=? AND author_id=? AND kind='DRAFT'",
          id,
          userId);
    else if ("REPLY".equals(kind)) {
      store.update(
          "DELETE FROM rm_demand_message WHERE demand_id=? AND author_id=? AND kind='DRAFT'",
          id,
          userId);
      store.update(
          "UPDATE rm_demand SET public_version=public_version+1,followup_at=NULL,update_time=CURRENT_TIMESTAMP WHERE id=?",
          id);
    }
    message(id, userId, kind, content);
    if ("REPLY".equals(kind)) notices.reply(d, content);
  }
  /** 填报者追问本人需求，重新进入经办人与单据管理员的待办，不增加填报者未读。 */
  @Transactional
  public void followUp(String id, String content, Long userId) {
    access.requireEnabled();
    Map<String, Object> d =
        store.one(
            "SELECT id,form_key,submitter_id,anonymous,handler_id,title FROM rm_demand WHERE id=? AND deleted_at IS NULL FOR UPDATE",
            id);
    if (d == null) throw new BaseException("需求不存在或无权访问", 403);
    if (userId == null
        || !userId.equals(number(d.get("submitterId")))
        || flag(d.get("anonymous")))
      throw new BaseException("仅填报人本人可追问", 403);
    if (store.count(
            "SELECT COUNT(*) FROM fm_user_form WHERE form_key=? AND is_deleted=FALSE",
            d.get("formKey"))
        == 0) throw new BaseException("该收集单已删除", 403);
    requireWorkflow(d.get("formKey").toString());
    approval.requireApproved(d);
    content = text(content, 10000);
    store.update(
        "UPDATE rm_demand SET followup_at=CURRENT_TIMESTAMP,update_time=CURRENT_TIMESTAMP WHERE id=?",
        id);
    message(id, userId, "FOLLOWUP", content);
    notices.followUp(d, content);
  }
  /** 按客户端实际读到的版本标记已读，防止并发更新被错误清除。 */
  @Transactional
  public void read(String type, String id, long version, Long userId) {
    if (userId == null) throw new BaseException("请先登录", 401);
    long current;
    if ("DEMAND".equals(type)) {
      Map<String, Object> d = demand(id, userId, null, false);
      current = number(d.get("publicVersion"));
    } else if ("PUBLICATION".equals(type)) {
      current = number(publication(id, userId).get("version"));
    } else throw new BaseException("已读类型无效");
    long seen = Math.max(0, Math.min(version, current));
    if (store.update(
            "UPDATE rm_demand_read SET seen_version=GREATEST(seen_version,?) WHERE user_id=? AND object_type=? AND object_id=?",
            seen,
            userId,
            type,
            id)
        == 0) {
      try {
        store.update(
            "INSERT INTO rm_demand_read(user_id,object_type,object_id,seen_version) VALUES(?,?,?,?)",
            userId,
            type,
            id,
            seen);
      } catch (DuplicateKeyException e) {
        store.update(
            "UPDATE rm_demand_read SET seen_version=GREATEST(seen_version,?) WHERE user_id=? AND object_type=? AND object_id=?",
            seen,
            userId,
            type,
            id);
      }
    }
    notices.readForObject(userId, type, id);
  }
  /** 已公示列表：完整工单展示的实时工单信息，简要公示展示审核快照。 */
  public List<Map<String, Object>> publications(Long userId, boolean includeArchived) {
    access.requireEnabled();
    if (userId == null) throw new BaseException("请先登录", 401);
    boolean global = access.globalAdmin(userId);
    DemandGrants grants = access.effectiveGrants(userId);
    StringBuilder sql =
        new StringBuilder(
            "SELECT p.id,p.demand_id,p.mode,p.summary,p.version,p.archived_at,p.title AS brief_title,d.title,d.request_no,d.submitter_name,d.decision,d.progress,d.approval_status,d.create_time,d.update_time,d.form_key,u.name AS form_name,h.name AS handler_name,CASE WHEN p.version>COALESCE(r.seen_version,0) THEN TRUE ELSE FALSE END AS unread FROM rm_demand_publication p JOIN rm_demand d ON d.id=p.demand_id JOIN rm_demand_form f ON f.form_key=d.form_key JOIN fm_user_form u ON u.form_key=d.form_key AND u.is_deleted=FALSE LEFT JOIN ac_user h ON h.id=d.handler_id LEFT JOIN rm_demand_read r ON r.object_type='PUBLICATION' AND r.object_id=p.id AND r.user_id=? WHERE p.published=TRUE AND p.deleted_at IS NULL AND d.deleted_at IS NULL");
    List<Object> args = new ArrayList<>();
    args.add(userId);
    if (!includeArchived) {
      sql.append(" AND p.archived_at IS NULL");
    } else if (!global) {
      sql.append(" AND (p.archived_at IS NULL");
      Set<String> managed = grants.manageForms();
      if (!managed.isEmpty()) {
        sql.append(" OR d.form_key IN (");
        boolean first = true;
        for (String key : managed) {
          if (!first) sql.append(',');
          sql.append('?');
          args.add(key);
          first = false;
        }
        sql.append(')');
      }
      sql.append(')');
    }
    sql.append(" AND (f.visibility='LOGIN'");
    if (!global && !grants.allForms().isEmpty()) {
      sql.append(" OR d.form_key IN (");
      boolean first = true;
      for (String key : grants.allForms()) {
        if (!first) sql.append(',');
        sql.append('?');
        args.add(key);
        first = false;
      }
      sql.append(')');
    }
    sql.append(" OR ?=TRUE) ORDER BY d.update_time DESC,p.id");
    args.add(global);
    List<Map<String, Object>> rows = store.rows(sql.toString(), args.toArray());
    for (Map<String, Object> row : rows) {
      String key = String.valueOf(row.get("formKey"));
      String mode = "BRIEF".equalsIgnoreCase(str(row.get("mode"))) ? "BRIEF" : "FULL";
      Object briefTitle = row.remove("briefTitle");
      row.put("mode", mode);
      if ("BRIEF".equals(mode) && briefTitle != null && !str(briefTitle).isEmpty())
        row.put("title", briefTitle);
      row.put("canManage", global || grants.canManage(key));
      row.put("archived", row.remove("archivedAt") != null);
    }
    applyOverviews(rows, "demandId");
    return rows;
  }
  /** 已公示单条：完整工单返回工单标识，简要公示返回审核快照。 */
  public Map<String, Object> publication(String id, Long userId) {
    if (userId == null) throw new BaseException("请先登录", 401);
    Map<String, Object> p =
        store.one(
            "SELECT p.id,p.demand_id,p.mode,p.title,p.summary,p.content,p.version,p.archived_at,d.title AS demand_title,d.form_key,u.name AS form_name FROM rm_demand_publication p JOIN rm_demand d ON d.id=p.demand_id JOIN fm_user_form u ON u.form_key=d.form_key AND u.is_deleted=FALSE WHERE p.id=? AND p.published=TRUE AND p.deleted_at IS NULL AND d.deleted_at IS NULL",
            id);
    if (p == null) throw new BaseException("公示不存在或已删除", 403);
    String formKey = p.get("formKey").toString();
    boolean manage = access.manage(formKey, userId);
    boolean archived = p.remove("archivedAt") != null;
    if (archived && !manage) throw new BaseException("公示已归档", 403);
    Map<String, Object> form = access.form(formKey);
    if (form == null || (!access.visible(form, userId) && !access.table(formKey, userId)))
      throw new BaseException("无公示阅读权限", 403);
    p.remove("formKey");
    Object demandTitle = p.remove("demandTitle");
    String mode = "BRIEF".equalsIgnoreCase(str(p.get("mode"))) ? "BRIEF" : "FULL";
    p.put("mode", mode);
    if ("BRIEF".equals(mode)) {
      if (str(p.get("title")).isEmpty()) p.put("title", demandTitle);
    } else {
      // 完整工单直接打开工单详情，不再展示历史审核快照。
      p.put("title", demandTitle);
      p.remove("summary");
      p.remove("content");
    }
    p.put("archived", archived);
    p.put("canManage", manage);
    return p;
  }
  /** 单据管理员发布完整工单或简要公示，更新版本后重新触发未读提示。 */
  @Transactional
  public void publish(String id, Map<String, Object> body, Long userId) {
    Map<String, Object> d = demand(id, userId, null, true);
    access.requireManage(d.get("formKey").toString(), userId);
    Map<String, Object> old =
        store.one("SELECT * FROM rm_demand_publication WHERE demand_id=? FOR UPDATE", id);
    long expected = number(body.getOrDefault("version", 0));
    if (old != null && expected != number(old.get("version")))
      throw new BaseException("公示已变化，请刷新后重试", 409);
    boolean publish = flag(body.get("published"));
    if (publish) requireWorkflow(d.get("formKey").toString());
    if (!publish) {
      if (old != null) {
        store.update(
            "UPDATE rm_demand_publication SET published=FALSE,version=version+1,update_time=CURRENT_TIMESTAMP WHERE demand_id=?",
            id);
        notices.deleteForPublication(String.valueOf(old.get("id")));
      }
      message(id, userId, "AUDIT", "撤回公示");
      return;
    }
    boolean brief = "BRIEF".equalsIgnoreCase(str(body.get("mode")));
    String title = clip(str(d.get("title")), 200);
    if (title.isEmpty()) title = "需求公示";
    String summary = "", content = "";
    if (brief) {
      String briefTitle = clip(str(body.get("title")), 200);
      if (!briefTitle.isEmpty()) title = briefTitle;
      summary = clip(str(body.get("summary")), 2000);
      content = clip(str(body.get("content")), 20000);
      if (content.isEmpty()) throw new BaseException("请填写简要公示正文", 409);
    }
    savePublished(id, d, userId, old, brief ? "BRIEF" : "FULL", title, summary, content, "发布公示");
  }
  /** 批量公示公开完整工单，不要求已有采纳结果；已发布时幂等返回。 */
  @Transactional
  public Map<String, Object> autoPublish(String id, Long revision, Long userId) {
    Map<String, Object> d = demand(id, userId, null, true);
    access.requireManage(d.get("formKey").toString(), userId);
    requireWorkflow(d.get("formKey").toString());
    checkRevision(d, revision);
    Map<String, Object> old =
        store.one("SELECT * FROM rm_demand_publication WHERE demand_id=? FOR UPDATE", id);
    Map<String, Object> result = new LinkedHashMap<>();
    if (old != null && flag(old.get("published")) && old.get("deletedAt") == null) {
      result.put("published", true);
      result.put("unchanged", true);
      return result;
    }
    String title = clip(str(d.get("title")), 200);
    if (title.isEmpty()) title = "需求公示";
    savePublished(id, d, userId, old, "FULL", title, "", "", "自动生成并发布公示");
    store.update(
        "UPDATE rm_demand SET revision=revision+1,update_time=CURRENT_TIMESTAMP WHERE id=?", id);
    result.put("published", true);
    result.put("unchanged", false);
    return result;
  }
  /** 写入或更新公示记录，清空不公示标记并通知可见人员。 */
  private void savePublished(
      String id,
      Map<String, Object> d,
      Long userId,
      Map<String, Object> old,
      String mode,
      String title,
      String summary,
      String content,
      String action) {
    if (old == null)
      store.update(
          "INSERT INTO rm_demand_publication(id,demand_id,title,summary,content,published,version,decision,progress,mode) VALUES(?,?,?,?,?,TRUE,1,?,?,?)",
          id(),
          id,
          title,
          summary,
          content,
          d.get("decision"),
          d.get("progress"),
          mode);
    else
      store.update(
          "UPDATE rm_demand_publication SET title=?,summary=?,content=?,mode=?,published=TRUE,archived_at=NULL,archived_by=NULL,deleted_at=NULL,deleted_by=NULL,version=version+1,decision=?,progress=?,update_time=CURRENT_TIMESTAMP WHERE demand_id=?",
          title,
          summary,
          content,
          mode,
          d.get("decision"),
          d.get("progress"),
          id);
    store.update("UPDATE rm_demand SET publication_skipped=FALSE WHERE id=?", id);
    message(id, userId, "AUDIT", action);
    publishNotice(id, d, userId);
  }
  /** 记录不公示并移出待办；已公示需先撤回，不增加填报者未读版本。 */
  @Transactional
  public Map<String, Object> skipPublication(String id, Long revision, Long userId) {
    Map<String, Object> d = demand(id, userId, null, true);
    access.requireManage(d.get("formKey").toString(), userId);
    requireWorkflow(d.get("formKey").toString());
    approval.requireApproved(d);
    Map<String, Object> publication =
        store.one(
            "SELECT published,deleted_at FROM rm_demand_publication WHERE demand_id=? FOR UPDATE",
            id);
    if (publication != null
        && flag(publication.get("published"))
        && publication.get("deletedAt") == null)
      throw new BaseException("已公示需求不能跳过，请先撤回公示", 409);
    Map<String, Object> result = new LinkedHashMap<>();
    if (flag(d.get("publicationSkipped"))) {
      result.put("changed", false);
      result.put("skipped", true);
      return result;
    }
    checkRevision(d, revision);
    store.update(
        "UPDATE rm_demand SET publication_skipped=TRUE,revision=revision+1,update_time=CURRENT_TIMESTAMP WHERE id=?",
        id);
    message(id, userId, "AUDIT", "选择不公示");
    result.put("changed", true);
    result.put("skipped", true);
    return result;
  }

  /** 单据管理员归档或恢复公示；归档后员工端不再展示，可恢复。 */
  @Transactional
  public void archivePublication(String publicationId, Map<String, Object> body, Long userId) {
    Map<String, Object> peek =
        store.one("SELECT demand_id FROM rm_demand_publication WHERE id=?", publicationId);
    if (peek == null) throw new BaseException("公示不存在", 404);
    String demandId = peek.get("demandId").toString();
    Map<String, Object> d = demand(demandId, userId, null, true);
    access.requireManage(d.get("formKey").toString(), userId);
    Map<String, Object> old =
        store.one(
            "SELECT demand_id,version,published,deleted_at FROM rm_demand_publication WHERE id=? FOR UPDATE",
            publicationId);
    if (old == null) throw new BaseException("公示不存在", 404);
    if (old.get("deletedAt") != null) throw new BaseException("公示已删除", 409);
    if (!flag(old.get("published"))) throw new BaseException("公示未发布", 409);
    long expected = number(body.getOrDefault("version", 0));
    if (expected != number(old.get("version")))
      throw new BaseException("公示已变化，请刷新后重试", 409);
    boolean archived = flag(body.get("archived"));
    if (archived)
      store.update(
          "UPDATE rm_demand_publication SET archived_at=CURRENT_TIMESTAMP,archived_by=?,version=version+1,update_time=CURRENT_TIMESTAMP WHERE id=?",
          userId,
          publicationId);
    else
      store.update(
          "UPDATE rm_demand_publication SET archived_at=NULL,archived_by=NULL,version=version+1,update_time=CURRENT_TIMESTAMP WHERE id=?",
          publicationId);
    message(demandId, userId, "AUDIT", archived ? "归档公示" : "恢复公示");
    if (archived) notices.deleteForPublication(publicationId);
  }

  /** 单据管理员或全局管理员删除公示；保留记录与审计，需求可重新发布或跳过。 */
  @Transactional
  public void deletePublication(String publicationId, Map<String, Object> body, Long userId) {
    Map<String, Object> peek =
        store.one("SELECT demand_id FROM rm_demand_publication WHERE id=?", publicationId);
    if (peek == null) throw new BaseException("公示不存在", 404);
    String demandId = peek.get("demandId").toString();
    Map<String, Object> d = demand(demandId, userId, null, true);
    access.requireManage(d.get("formKey").toString(), userId);
    Map<String, Object> old =
        store.one(
            "SELECT demand_id,version,published,deleted_at FROM rm_demand_publication WHERE id=? FOR UPDATE",
            publicationId);
    if (old == null) throw new BaseException("公示不存在", 404);
    if (old.get("deletedAt") != null) return;
    if (!flag(old.get("published"))) throw new BaseException("公示未发布", 409);
    long expected = number(body.getOrDefault("version", 0));
    if (expected != number(old.get("version")))
      throw new BaseException("公示已变化，请刷新后重试", 409);
    store.update(
        "UPDATE rm_demand_publication SET deleted_at=CURRENT_TIMESTAMP,deleted_by=?,version=version+1,update_time=CURRENT_TIMESTAMP WHERE id=?",
        userId,
        publicationId);
    message(demandId, userId, "AUDIT", "删除公示");
    notices.deleteForPublication(publicationId);
  }

  /** 验证附件属于该原始需求，不接受任意 URL 下载。 */
  public String attachment(String id, String url, Long userId, String queryCode) {
    Map<String, Object> d = demand(id, userId, queryCode, false);
    Map<String, Object> raw =
        store.one("SELECT original_data FROM fm_user_form_data WHERE id=?", d.get("dataId"));
    if (raw == null || !containsUrl(store.json(raw.get("originalData")), url))
      throw new BaseException("无附件访问权限", 403);
    return url;
  }
  /** 递归精确匹配表单附件 URL，不能用子串判断。 */
  private boolean containsUrl(Object value, String url) {
    if (value instanceof Map) {
      Map<?, ?> m = (Map<?, ?>) value;
      if (url.equals(m.get("url"))) return true;
      for (Object child : m.values()) if (containsUrl(child, url)) return true;
    } else if (value instanceof Collection) {
      for (Object child : (Collection<?>) value) if (containsUrl(child, url)) return true;
    }
    return false;
  }
  /** 只收集收集单不允许进入回复、采纳或公示流程。 */
  private void requireWorkflow(String formKey) {
    Map<String, Object> config = access.form(formKey);
    if (config != null && flag(config.get("collectOnly")))
      throw new BaseException("该收集单仅收集信息，无需回复或公示", 409);
  }
  /** 发布公示后按可见范围发送站内消息；排除操作人。 */
  private void publishNotice(String demandId, Map<String, Object> demand, Long userId) {
    Map<String, Object> publication =
        store.one(
            "SELECT id,demand_id,title,summary FROM rm_demand_publication WHERE demand_id=?",
            demandId);
    if (publication == null) return;
    if (str(publication.get("summary")).isEmpty())
      publication.put("summary", "完整工单已公开，请在「需求公示」中查看。");
    publication.put("formKey", demand.get("formKey"));
    notices.publication(publication, userId);
  }
  /** 写入需求时间线消息。 */
  private void message(String id, Long userId, String kind, String content) {
    store.update(
        "INSERT INTO rm_demand_message(id,demand_id,author_id,author_name,kind,content) VALUES(?,?,?,?,?,?)",
        id(),
        id,
        userId,
        access.name(userId),
        kind,
        content);
  }
  /** 保护并发修改不覆盖前一人的结果。 */
  private void checkRevision(Map<String, Object> d, Long revision) {
    if (revision == null || !revision.equals(number(d.get("revision"))))
      throw new BaseException("需求已更新，请刷新后重试", 409);
  }
  /** 读取可空文字并去除首尾空白。 */
  private String str(Object value) {
    return value == null ? "" : value.toString().trim();
  }
  /** 限制导出或公示字段长度，不生成超长内容。 */
  private String clip(String value, int max) {
    return value.length() <= max ? value : value.substring(0, max);
  }
  /** 解析并校验分派/延期使用的新处理时限：空值表示不设置。 */
  private Timestamp futureDue(Object raw) {
    if (raw == null) return null;
    String text = raw.toString().trim();
    if (text.isEmpty() || "null".equalsIgnoreCase(text)) return null;
    Timestamp value = DemandRounds.timestamp(text);
    if (value == null) throw new BaseException("处理时限格式无效", 409);
    long now = System.currentTimeMillis();
    if (value.getTime() <= now) throw new BaseException("处理时限需晚于当前时间", 409);
    if (value.getTime() - now > 365L * 24 * 3600 * 1000)
      throw new BaseException("处理时限不能超过365天", 409);
    return value;
  }
  /** 按收集单临期阈值计算提醒起点；收集单未配置时默认提前 24 小时。 */
  private Timestamp warnAt(String formKey, Timestamp dueAt) {
    if (dueAt == null) return null;
    long hours = 24;
    Map<String, Object> config = access.form(formKey);
    if (config != null && config.get("dueWarnHours") != null) {
      Long configured = number(config.get("dueWarnHours"));
      if (configured != null) hours = configured;
    }
    hours = Math.max(0, Math.min(720, hours));
    return new Timestamp(dueAt.getTime() - hours * 3600_000L);
  }
  /** 时间线展示的本地时间，精确到分钟。 */
  private String timeText(Timestamp value) {
    return value == null
        ? ""
        : new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(value);
  }
  /** 空文字转 null，避免把空意见写入数据库。 */
  private String emptyToNull(String value) {
    return value == null || value.trim().isEmpty() ? null : value.trim();
  }
  /** 业务结果显示名称。 */
  private String decisionLabel(String s) {
    return "ACCEPTED".equals(s)
        ? "采纳"
        : "DEFERRED".equals(s) ? "暂缓" : "REJECTED".equals(s) ? "不采纳" : "待评估";
  }
  /** 实施进度显示名称。 */
  private String progressLabel(String s) {
    return "COMPLETED".equals(s) ? "已完成" : "IN_PROGRESS".equals(s) ? "实施中" : "待实施";
  }
}
