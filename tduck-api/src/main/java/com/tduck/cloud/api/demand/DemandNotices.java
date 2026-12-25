package com.tduck.cloud.api.demand;

import static com.tduck.cloud.api.demand.DemandStore.*;

import cn.hutool.json.JSONUtil;
import com.tduck.cloud.common.exception.BaseException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 站内消息：事件扇出、列表、已读与清理；外部渠道后续在此扩展。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DemandNotices {
  public static final String PUBLICATION = "PUBLICATION";
  public static final String NEW_DEMAND = "NEW_DEMAND";
  public static final String REPLY = "REPLY";
  public static final String RESULT = "RESULT";
  public static final String ASSIGN = "ASSIGN";
  public static final String FOLLOWUP = "FOLLOWUP";
  public static final String REQUIRED = "REQUIRED";
  public static final String REQUIRED_MANUAL = "REQUIRED_MANUAL";
  public static final String APPROVAL = "APPROVAL";
  public static final String APPROVAL_RESULT = "APPROVAL_RESULT";
  public static final String HANDLER_DUE = "HANDLER_DUE";
  public static final String HANDLER_OVERDUE = "HANDLER_OVERDUE";
  public static final String HANDLER_URGE = "HANDLER_URGE";
  public static final String SUBMITTER_URGE = "SUBMITTER_URGE";
  public static final String EXTENSION = "EXTENSION";
  public static final String EXTENSION_RESULT = "EXTENSION_RESULT";

  private final DemandStore store;
  private final DemandAccess access;
  private final DemandProperties properties;
  private final ApplicationEventPublisher publisher;
  private final DemandPush push;

  /** 未读消息数，供侧栏与铃铛角标使用。 */
  public long unread(Long userId) {
    if (userId == null) return 0;
    return store.count(
        "SELECT COUNT(*) FROM rm_demand_notice n WHERE n.user_id=? AND n.read_at IS NULL AND (n.demand_id IS NULL OR EXISTS(SELECT 1 FROM rm_demand d WHERE d.id=n.demand_id AND d.deleted_at IS NULL))",
        userId);
  }

  /** 当前用户的消息列表；包含已读，支持类型与未读筛选。 */
  public Map<String, Object> list(
      Long userId, String kind, boolean unreadOnly, int page, int size) {
    if (userId == null) throw new BaseException("请先登录", 401);
    StringBuilder where =
        new StringBuilder(
            " WHERE n.user_id=? AND (n.demand_id IS NULL OR EXISTS(SELECT 1 FROM rm_demand d WHERE d.id=n.demand_id AND d.deleted_at IS NULL))");
    List<Object> args = new ArrayList<>();
    args.add(userId);
    if (kind != null && !kind.trim().isEmpty()) {
      where.append(" AND n.kind=?");
      args.add(kind.trim().toUpperCase(Locale.ROOT));
    }
    if (unreadOnly) where.append(" AND n.read_at IS NULL");
    long total =
        store.count("SELECT COUNT(*)" + " FROM rm_demand_notice n" + where, args.toArray());
    int limit = Math.min(100, Math.max(1, size));
    int current = Math.max(1, page);
    List<Object> pageArgs = new ArrayList<>(args);
    pageArgs.add(limit);
    pageArgs.add((current - 1) * limit);
    List<Map<String, Object>> rows =
        store.rows(
            "SELECT n.id,n.kind,n.form_key,n.demand_id,n.publication_id,n.round_no,n.step_no,n.title,n.content,n.read_at,n.create_time"
                + " FROM rm_demand_notice n"
                + where
                + " ORDER BY n.create_time DESC,n.id DESC LIMIT ? OFFSET ?",
            pageArgs.toArray());
    for (Map<String, Object> row : rows) row.put("unread", row.get("readAt") == null);
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("rows", rows);
    result.put("total", total);
    result.put("page", current);
    result.put("size", limit);
    result.put("unread", unread(userId));
    return result;
  }

  /** 标记单条消息已读；不存在或不属于本人时拒绝。 */
  public void read(String id, Long userId) {
    if (userId == null) throw new BaseException("请先登录", 401);
    if (store.update(
            "UPDATE rm_demand_notice SET read_at=CURRENT_TIMESTAMP WHERE id=? AND user_id=? AND read_at IS NULL",
            id,
            userId)
        > 0) return;
    if (store.count("SELECT COUNT(*) FROM rm_demand_notice WHERE id=? AND user_id=?", id, userId)
        == 0) throw new BaseException("消息不存在或无权访问", 403);
  }

  /** 全部标记已读，返回更新条数。 */
  public int readAll(Long userId) {
    if (userId == null) throw new BaseException("请先登录", 401);
    return store.update(
        "UPDATE rm_demand_notice n SET read_at=CURRENT_TIMESTAMP WHERE n.user_id=? AND n.read_at IS NULL AND (n.demand_id IS NULL OR EXISTS(SELECT 1 FROM rm_demand d WHERE d.id=n.demand_id AND d.deleted_at IS NULL))",
        userId);
  }

  /** 打开需求/公示时同步清理对应消息未读，保持两套角标一致。 */
  public void readForObject(Long userId, String type, String objectId) {
    if (userId == null || objectId == null) return;
    if ("DEMAND".equals(type))
      store.update(
          "UPDATE rm_demand_notice SET read_at=CURRENT_TIMESTAMP WHERE user_id=? AND demand_id=? AND read_at IS NULL",
          userId,
          objectId);
    else if ("PUBLICATION".equals(type))
      store.update(
          "UPDATE rm_demand_notice SET read_at=CURRENT_TIMESTAMP WHERE user_id=? AND publication_id=? AND read_at IS NULL",
          userId,
          objectId);
  }

  /** 发布公示：按收集单可见范围扇出，排除操作人；重新发布时复用同一条消息。 */
  @Transactional
  public void publication(Map<String, Object> publication, Long operator) {
    try {
      Object formKeyValue = publication.get("formKey");
      if (formKeyValue == null) return;
      String formKey = String.valueOf(formKeyValue);
      Map<String, Object> form = access.form(formKey);
      if (form == null) return;
      Set<Long> recipients = audience(form);
      recipients.remove(operator);
      String title = clip("新公示：" + str(publication.get("title")), 200);
      String content = clip(str(publication.get("summary")), 1000);
      String demandId = str(publication.get("demandId"));
      String publicationId = str(publication.get("id"));
      List<Object[]> inserts = new ArrayList<>();
      List<DemandNoticeCreatedEvent> events = new ArrayList<>();
      for (Long userId : recipients) {
        Map<String, Object> existing =
            store.one(
                "SELECT id FROM rm_demand_notice WHERE user_id=? AND kind=? AND publication_id=?",
                userId,
                PUBLICATION,
                publicationId);
        if (existing != null) {
          String noticeId = str(existing.get("id"));
          store.update(
              "UPDATE rm_demand_notice SET title=?,content=?,demand_id=?,read_at=NULL,create_time=CURRENT_TIMESTAMP WHERE id=?",
              title,
              content,
              emptyToNull(demandId),
              noticeId);
          events.add(
              new DemandNoticeCreatedEvent(
                  noticeId,
                  userId,
                  PUBLICATION,
                  formKey,
                  emptyToNull(demandId),
                  publicationId,
                  null,
                  null,
                  title,
                  content,
                  null));
          continue;
        }
        String noticeId = id();
        inserts.add(
            new Object[] {
              noticeId,
              userId,
              PUBLICATION,
              formKey,
              emptyToNull(demandId),
              publicationId,
              null,
              title,
              content
            });
        events.add(
            new DemandNoticeCreatedEvent(
                noticeId,
                userId,
                PUBLICATION,
                formKey,
                emptyToNull(demandId),
                publicationId,
                null,
                null,
                title,
                content,
                null));
      }
      store.batch(
          "INSERT INTO rm_demand_notice(id,user_id,kind,form_key,demand_id,publication_id,round_no,title,content)"
              + " VALUES(?,?,?,?,?,?,?,?,?)",
          inserts);
      if (publisher != null) for (DemandNoticeCreatedEvent event : events) publisher.publishEvent(event);
    } catch (Exception error) {
      log.warn("发布公示消息失败：{}", publication.get("id"), error);
    }
  }

  /** 新需求提交：通知该收集单的单据管理员；提交人是唯一管理员时也通知本人。 */
  @Transactional
  public void newDemand(Map<String, Object> demand) {
    try {
      String formKey = str(demand.get("formKey"));
      if (formKey.isEmpty()) return;
      Long submitter = number(demand.get("submitterId"));
      Set<Long> recipients = managers(formKey);
      boolean soleManager = recipients.size() == 1 && recipients.contains(submitter);
      if (!soleManager) recipients.remove(submitter);
      String title = "有新的需求待处理";
      String content = newDemandContent(demand, formKey);
      for (Long userId : recipients) {
        if (store.count(
                "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=? AND kind=? AND demand_id=?",
                userId,
                NEW_DEMAND,
                str(demand.get("id")))
            > 0) continue;
        insert(
            userId,
            NEW_DEMAND,
            formKey,
            str(demand.get("id")),
            null,
            null,
            title,
            content);
      }
    } catch (Exception error) {
      log.warn("新需求消息失败：{}", demand.get("id"), error);
    }
  }

  /** 管理员代录：仅通知被代录的填报人，不向全部管理员扇出，避免批量导入形成消息风暴。 */
  public void entry(Map<String, Object> demand, Long submitterId, Long operatorId) {
    try {
      if (submitterId == null || submitterId.equals(operatorId)) return;
      String formKey = str(demand.get("formKey"));
      String demandId = str(demand.get("id"));
      if (formKey.isEmpty() || demandId.isEmpty()) return;
      if (store.count(
              "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=? AND kind=? AND demand_id=?",
              submitterId,
              NEW_DEMAND,
              demandId)
          > 0) return;
      insert(
          submitterId,
          NEW_DEMAND,
          formKey,
          demandId,
          null,
          null,
          "管理员已为你录入需求",
          newDemandContent(demand, formKey));
    } catch (Exception error) {
      log.warn("代录消息失败：{}", demand.get("id"), error);
    }
  }

  /** 新需求正文：单据、填报人、部门、时间、单号与内容。 */
  private String newDemandContent(Map<String, Object> demand, String formKey) {
    boolean anonymous = flag(demand.get("anonymous"));
    StringBuilder text = new StringBuilder("单据：").append(formName(formKey));
    String submitter = anonymous ? "匿名" : str(demand.get("submitterName")).trim();
    if (!anonymous && submitter.isEmpty()) {
      Long userId = number(demand.get("submitterId"));
      submitter = userId == null ? "用户" : access.name(userId);
    }
    text.append("\n填报人：").append(submitter.isEmpty() ? "用户" : submitter);
    if (!anonymous) {
      String departments = departmentText(demand.get("department"));
      if (!departments.isEmpty()) text.append(" · 部门：").append(departments);
    }
    String submitted = submittedAt(demand);
    if (!submitted.isEmpty()) text.append("\n时间：").append(submitted);
    return clip(text.toString(), 1000);
  }

  private String formName(String formKey) {
    try {
      Map<String, Object> row =
          store.one(
              "SELECT name FROM fm_user_form WHERE form_key=? AND is_deleted=FALSE", formKey);
      String name = row == null ? "" : str(row.get("name")).trim();
      return name.isEmpty() ? formKey : name;
    } catch (Exception error) {
      return formKey;
    }
  }

  private String departmentText(Object raw) {
    if (raw == null) return "";
    String text = str(raw).trim();
    if (text.isEmpty() || "null".equalsIgnoreCase(text)) return "";
    try {
      List<String> parts = new ArrayList<>();
      for (String value : JSONUtil.parseArray(text).toList(String.class)) {
        String item = value == null ? "" : value.trim();
        if (!item.isEmpty()) parts.add(item);
      }
      return String.join(" / ", parts);
    } catch (Exception error) {
      return text;
    }
  }

  private String submittedAt(Map<String, Object> demand) {
    Object demandId = demand.get("id");
    if (demandId != null) {
      try {
        Map<String, Object> row =
            store.one(
                "SELECT CONCAT('', create_time) AS submitted_at FROM rm_demand WHERE id=?",
                str(demandId));
        if (row != null) {
          String text = str(row.get("submittedAt")).trim();
          if (text.length() >= 16) return text.substring(0, 16);
          if (!text.isEmpty()) return text;
        }
      } catch (Exception error) {
        log.debug("读取需求提交时间失败：{}", demandId, error);
      }
    }
    return timeText(demand.get("createTime"));
  }

  private String timeText(Object value) {
    if (value == null) return "";
    try {
      Instant instant;
      if (value instanceof Timestamp) instant = ((Timestamp) value).toInstant();
      else if (value instanceof java.util.Date) instant = ((java.util.Date) value).toInstant();
      else if (value instanceof LocalDateTime)
        instant = ((LocalDateTime) value).atZone(zone()).toInstant();
      else return str(value);
      return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").format(instant.atZone(zone()));
    } catch (Exception error) {
      return str(value);
    }
  }

  /** 正式回复：通知非匿名填报者本人。 */
  @Transactional
  public void reply(Map<String, Object> demand, String content) {
    notifySubmitter(demand, REPLY, "您的需求有新回复", content);
  }

  /** 采纳结果/进度更新：通知非匿名填报者本人。 */
  @Transactional
  public void result(Map<String, Object> demand, String text) {
    notifySubmitter(demand, RESULT, "处理结果更新", text + " · " + str(demand.get("title")));
  }

  /** 分派：通知新经办人；消息附带本次处理时限，便于经办人直接看到期限。 */
  @Transactional
  public boolean assign(
      Map<String, Object> demand, Long handlerId, Long operator, Timestamp dueAt) {
    try {
      if (handlerId == null || handlerId.equals(operator)) return false;
      if (store.count("SELECT COUNT(*) FROM ac_user WHERE id=? AND deleted=FALSE", handlerId) == 0) {
        log.info("跳过分派提醒：经办人 {} 不存在或已停用，需求 {}", handlerId, demand.get("id"));
        return false;
      }
      Map<String, Object> form =
          store.one("SELECT name FROM fm_user_form WHERE form_key=?", str(demand.get("formKey")));
      String formName =
          form == null || form.get("name") == null ? "需求收集" : form.get("name").toString();
      String content =
          "「"
              + formName
              + "」"
              + str(demand.get("title"))
              + "已分派给您"
              + (dueAt == null ? "" : "，处理时限：" + timeText(dueAt));
      insert(
          handlerId,
          ASSIGN,
          str(demand.get("formKey")),
          str(demand.get("id")),
          null,
          null,
          "有新的需求分派给您",
          clip(content, 1000));
      return true;
    } catch (Exception error) {
      log.warn("分派消息失败：{}", demand.get("id"), error);
      return false;
    }
  }

  /** 旧调用兼容：不附处理时限。 */
  public boolean assign(Map<String, Object> demand, Long handlerId, Long operator) {
    return assign(demand, handlerId, operator, null);
  }

  /** 填报者追问：通知经办人与全部单据管理员，排除追问人。 */
  @Transactional
  public void followUp(Map<String, Object> demand, String content) {
    try {
      String formKey = str(demand.get("formKey"));
      Long submitter = number(demand.get("submitterId"));
      Set<Long> recipients = new LinkedHashSet<>();
      Long handler = number(demand.get("handlerId"));
      if (handler != null) recipients.add(handler);
      recipients.addAll(managers(formKey));
      recipients.remove(submitter);
      String title = "填报者追问";
      String text = clip(content, 1000);
      for (Long userId : recipients)
        if (store.count("SELECT COUNT(*) FROM ac_user WHERE id=? AND deleted=FALSE", userId) > 0)
          insert(userId, FOLLOWUP, formKey, str(demand.get("id")), null, null, title, text);
    } catch (Exception error) {
      log.warn("追问消息失败：{}", demand.get("id"), error);
    }
  }

  /** 提交待部门主管审批：通知当前级全部候选人，按级去重。 */
  @Transactional
  public void approvalTask(
      Map<String, Object> demand, int stepNo, String deptName, List<Map<String, Object>> approvers) {
    try {
      String demandId = str(demand.get("id"));
      String title = "有新的需求待您审批";
      String content =
          clip(
              str(demand.get("title"))
                  + (deptName == null || deptName.isEmpty()
                      ? ""
                      : " · 第" + stepNo + "级 " + deptName),
              1000);
      for (Map<String, Object> approver : approvers) {
        Long userId = number(approver.get("userId"));
        if (userId == null) continue;
        if (store.count("SELECT COUNT(*) FROM ac_user WHERE id=? AND deleted=FALSE", userId) == 0)
          continue;
        if (store.count(
                "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=? AND kind=? AND demand_id=? AND step_no=?",
                userId,
                APPROVAL,
                demandId,
                stepNo)
            > 0) continue;
        insertWithStep(
            userId,
            APPROVAL,
            str(demand.get("formKey")),
            demandId,
            null,
            null,
            stepNo,
            title,
            content);
      }
    } catch (Exception error) {
      log.warn("审批任务消息失败：{}", demand.get("id"), error);
    }
  }

  /** 旧单级兼容：无步骤号。 */
  @Transactional
  public void approvalTask(Map<String, Object> demand, Long leaderId) {
    try {
      if (leaderId == null) return;
      String demandId = str(demand.get("id"));
      if (store.count(
              "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=? AND kind=? AND demand_id=?",
              leaderId,
              APPROVAL,
              demandId)
          > 0) return;
      insert(
          leaderId,
          APPROVAL,
          str(demand.get("formKey")),
          demandId,
          null,
          null,
          "有新的需求待您审批",
          clip(str(demand.get("title")), 1000));
    } catch (Exception error) {
      log.warn("审批任务消息失败：{}", demand.get("id"), error);
    }
  }

  /** 当前级处理完成后，把该级全部待审批消息置为已读（含操作人）。 */
  public void readApprovalStep(String demandId, int stepNo) {
    if (demandId == null) return;
    store.update(
        "UPDATE rm_demand_notice SET read_at=CURRENT_TIMESTAMP WHERE kind=? AND demand_id=? AND step_no=? AND read_at IS NULL",
        APPROVAL,
        demandId,
        stepNo);
  }

  /** 审批结果：通知填报人。 */
  @Transactional
  public void approvalResult(Map<String, Object> demand, boolean approved, String comment) {
    try {
      Long submitter = number(demand.get("submitterId"));
      if (submitter == null || flag(demand.get("anonymous"))) return;
      insert(
          submitter,
          APPROVAL_RESULT,
          str(demand.get("formKey")),
          str(demand.get("id")),
          null,
          null,
          approved ? "部门主管已通过审批" : "部门主管驳回审批",
          clip(comment == null || comment.isEmpty() ? str(demand.get("title")) : comment, 1000));
    } catch (Exception error) {
      log.warn("审批结果消息失败：{}", demand.get("id"), error);
    }
  }

  /** 待填报提醒：同一用户、同一收集单、同一轮、同一天只保留一条。 */
  @Transactional
  public void requiredReminder(
      Map<String, Object> form, Long userId, String formName, Timestamp endTime) {
    try {
      if (userId == null) return;
      String formKey = str(form.get("formKey"));
      Long roundValue = number(form.get("roundNo"));
      int roundNo = roundValue == null ? 0 : roundValue.intValue();
      Timestamp dayStart =
          Timestamp.from(LocalDate.now(zone()).atStartOfDay(zone()).toInstant());
      if (store.count(
              "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=? AND kind=? AND form_key=? AND round_no=? AND create_time>=?",
              userId,
              REQUIRED,
              formKey,
              roundNo,
              dayStart)
          > 0) return;
      String deadline =
          endTime == null
              ? ""
              : endTime.toInstant().atZone(zone()).toLocalDateTime().toString().replace('T', ' ');
      insert(
          userId,
          REQUIRED,
          formKey,
          null,
          null,
          roundNo,
          endTime,
          "待填报提醒",
          clip(
              "「"
                  + formName
                  + "」本轮需求征集将于 "
                  + deadline
                  + " 截止，您尚未提交，请及时填报。",
              1000));
    } catch (Exception error) {
      log.warn("待填报提醒失败：{}", form.get("formKey"), error);
    }
  }

  /** 管理员手动提醒必填人：同一用户、同一收集单、同一轮、同一天只提醒一次；钉钉推送沿用待填报提醒通道。 */
  @Transactional
  public boolean manualRequiredReminder(
      Map<String, Object> form, Long userId, String formName, Timestamp endTime, Long operator) {
    try {
      if (form == null || userId == null) return false;
      if (store.count("SELECT COUNT(*) FROM ac_user WHERE id=? AND deleted=FALSE", userId) == 0)
        return false;
      String formKey = str(form.get("formKey"));
      Long roundValue = number(form.get("roundNo"));
      int roundNo = roundValue == null ? 0 : roundValue.intValue();
      Timestamp dayStart =
          Timestamp.from(LocalDate.now(zone()).atStartOfDay(zone()).toInstant());
      if (store.count(
              "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=? AND kind=? AND form_key=? AND round_no=? AND create_time>=?",
              userId,
              REQUIRED_MANUAL,
              formKey,
              roundNo,
              dayStart)
          > 0) return false;
      String deadline =
          endTime == null
              ? ""
              : endTime.toInstant().atZone(zone()).toLocalDateTime().toString().replace('T', ' ');
      String actor = operator == null ? "单据管理员" : access.name(operator);
      String title = "待填报提醒";
      String content =
          clip(
              actor
                  + "提醒您填报「"
                  + formName
                  + "」"
                  + (deadline.isEmpty()
                      ? "，您尚未提交，请及时填报。"
                      : "，本轮需求征集将于 " + deadline + " 截止，您尚未提交，请及时填报。"),
              1000);
      insert(
          userId,
          REQUIRED_MANUAL,
          REQUIRED,
          formKey,
          null,
          null,
          roundNo,
          endTime,
          title,
          content);
      return true;
    } catch (Exception error) {
      log.warn("手动待填报提醒失败：{}", form == null ? null : form.get("formKey"), error);
      return false;
    }
  }

  /** 经办人处理时限提醒：临期与超期各自按天去重，只发经办人本人。 */
  @Transactional
  public boolean deadlineReminder(
      Map<String, Object> demand, Long handlerId, String kind, Timestamp dueAt, Timestamp now) {
    try {
      if (handlerId == null || dueAt == null || now == null) return false;
      if (store.count("SELECT COUNT(*) FROM ac_user WHERE id=? AND deleted=FALSE", handlerId) == 0)
        return false;
      String demandId = str(demand.get("id"));
      Timestamp dayStart = startOfDay(now);
      if (store.count(
              "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=? AND kind=? AND demand_id=? AND create_time>=?",
              handlerId,
              kind,
              demandId,
              dayStart)
          > 0) return false;
      String title = HANDLER_OVERDUE.equals(kind) ? "处理时限已超期" : "处理时限临期提醒";
      String content =
          "「"
              + str(demand.get("title"))
              + "」处理时限"
              + (HANDLER_OVERDUE.equals(kind) ? "已于 " : "将于 ")
              + timeText(dueAt)
              + (HANDLER_OVERDUE.equals(kind) ? " 超期，请尽快处理。" : " 到期，请及时处理。");
      insert(handlerId, kind, str(demand.get("formKey")), demandId, null, null, title, content);
      return true;
    } catch (Exception error) {
      log.warn("处理时限提醒失败：{}", demand.get("id"), error);
      return false;
    }
  }

  /** 管理员催办经办人；同一需求每人每天只落一条消息。返回消息是否成功落库。 */
  @Transactional
  public boolean urge(Map<String, Object> demand, Long handlerId, Long operator, String message) {
    try {
      if (handlerId == null) return false;
      if (store.count("SELECT COUNT(*) FROM ac_user WHERE id=? AND deleted=FALSE", handlerId) == 0)
        return false;
      String demandId = str(demand.get("id"));
      String actor = operator == null ? "单据管理员" : access.name(operator);
      String content =
          actor
              + "催办：「"
              + str(demand.get("title"))
              + "」"
              + (demand.get("dueAt") == null ? "请尽快处理。" : "处理时限为 " + timeText(demand.get("dueAt")) + "，请尽快处理。");
      if (message != null && !message.trim().isEmpty())
        content = content + " 附言：" + clip(message.trim(), 500);
      insert(
          handlerId,
          HANDLER_URGE,
          str(demand.get("formKey")),
          demandId,
          null,
          null,
          "经办催办提醒",
          clip(content, 1000));
      return true;
    } catch (Exception error) {
      log.warn("催办消息失败：{}", demand.get("id"), error);
      return false;
    }
  }

  /** 提交人催办尚未进入经办处理的需求：通知该收集单的单据管理员（在职且排除操作人）。 */
  public Set<Long> urgeManagerRecipients(String formKey, Long operator) {
    Set<Long> recipients = managers(formKey);
    if (operator != null) recipients.remove(operator);
    return recipients;
  }

  /**
   * 提交人催办待分派/审批中/经办人不可用的需求；站内消息使用提交人催办类型，钉钉事件沿用经办催办配置与链接。
   */
  @Transactional
  public boolean urgeManagers(Map<String, Object> demand, Long operator, String message) {
    try {
      String formKey = str(demand.get("formKey"));
      String demandId = str(demand.get("id"));
      if (formKey.isEmpty() || demandId.isEmpty()) return false;
      Set<Long> recipients = urgeManagerRecipients(formKey, operator);
      if (recipients.isEmpty()) return false;
      String state;
      if (DemandApproval.PENDING.equals(str(demand.get("approvalStatus"))))
        state = "该需求正在等待主管审批，请关注处理进度";
      else if (number(demand.get("handlerId")) == null)
        state = "该需求尚未分派经办人，请尽快分派";
      else state = "当前经办人暂不可用，请重新分派";
      String actor = operator == null ? "提交人" : access.name(operator);
      String content = actor + "催办：「" + str(demand.get("title")) + "」" + state + "。";
      if (message != null && !message.trim().isEmpty())
        content = content + " 附言：" + clip(message.trim(), 500);
      content = clip(content, 1000);
      boolean sent = false;
      for (Long userId : recipients) {
        if (userId == null) continue;
        if (store.count("SELECT COUNT(*) FROM ac_user WHERE id=? AND deleted=FALSE", userId) == 0)
          continue;
        insert(
            userId,
            SUBMITTER_URGE,
            HANDLER_URGE,
            formKey,
            demandId,
            null,
            null,
            null,
            "需求待处理催办",
            content);
        sent = true;
      }
      return sent;
    } catch (Exception error) {
      log.warn("催办单据管理员消息失败：{}", demand.get("id"), error);
      return false;
    }
  }

  /** 经办人申请延期：通知本收集单全部单据管理员。 */
  @Transactional
  public void extensionRequest(
      Map<String, Object> demand, Long handlerId, String reason, Timestamp from, Timestamp to) {
    try {
      String formKey = str(demand.get("formKey"));
      String demandId = str(demand.get("id"));
      String applicant = handlerId == null ? "经办人" : access.name(handlerId);
      String content =
          applicant
              + "申请将「"
              + str(demand.get("title"))
              + "」处理时限由 "
              + timeText(from)
              + " 延至 "
              + timeText(to)
              + "。原因："
              + clip(reason, 800);
      for (Long manager : managers(formKey)) {
        if (manager == null || manager.equals(handlerId)) continue;
        if (store.count("SELECT COUNT(*) FROM ac_user WHERE id=? AND deleted=FALSE", manager) == 0)
          continue;
        insert(
            manager,
            EXTENSION,
            formKey,
            demandId,
            null,
            null,
            "经办人申请延期",
            clip(content, 1000));
      }
    } catch (Exception error) {
      log.warn("延期申请消息失败：{}", demand.get("id"), error);
    }
  }

  /** 延期审批结果：通知经办人。 */
  @Transactional
  public void extensionResult(
      Map<String, Object> demand, Long handlerId, boolean approved, Timestamp dueAt, String comment) {
    try {
      if (handlerId == null) return;
      if (store.count("SELECT COUNT(*) FROM ac_user WHERE id=? AND deleted=FALSE", handlerId) == 0)
        return;
      String content =
          approved
              ? "您对「"
                  + str(demand.get("title"))
                  + "」的延期申请已通过，处理时限更新为 "
                  + timeText(dueAt)
                  + "。"
              : "您对「"
                  + str(demand.get("title"))
                  + "」的延期申请未通过，原处理时限保持 "
                  + timeText(dueAt)
                  + "。";
      if (comment != null && !comment.trim().isEmpty())
        content = content + " 审批意见：" + clip(comment.trim(), 500);
      insert(
          handlerId,
          EXTENSION_RESULT,
          str(demand.get("formKey")),
          str(demand.get("id")),
          null,
          null,
          approved ? "延期申请已通过" : "延期申请未通过",
          clip(content, 1000));
    } catch (Exception error) {
      log.warn("延期结果消息失败：{}", demand.get("id"), error);
    }
  }

  private Timestamp startOfDay(Timestamp now) {
    return Timestamp.from(now.toInstant().atZone(zone()).toLocalDate().atStartOfDay(zone()).toInstant());
  }

  /** 需求移入回收站时只取消待发钉钉推送，站内通知保留到恢复或彻底删除。 */
  public void cancelPushForDemand(String demandId) {
    if (demandId != null && push != null) push.cancelDemand(demandId);
  }

  public void deleteForDemand(String demandId) {
    if (demandId != null) {
      if (push != null) push.cancelDemand(demandId);
      store.update("DELETE FROM rm_demand_notice WHERE demand_id=?", demandId);
    }
  }

  public void deleteForPublication(String publicationId) {
    if (publicationId != null)
      store.update("DELETE FROM rm_demand_notice WHERE publication_id=?", publicationId);
  }

  public void deleteForForm(String formKey) {
    if (formKey != null) {
      if (push != null) push.cancelForm(formKey);
      store.update("DELETE FROM rm_demand_notice WHERE form_key=?", formKey);
    }
  }

  private void notifySubmitter(
      Map<String, Object> demand, String kind, String title, String content) {
    try {
      Long submitter = number(demand.get("submitterId"));
      if (submitter == null || flag(demand.get("anonymous"))) return;
      if (store.count("SELECT COUNT(*) FROM ac_user WHERE id=? AND deleted=FALSE", submitter) == 0)
        return;
      insert(
          submitter,
          kind,
          str(demand.get("formKey")),
          str(demand.get("id")),
          null,
          null,
          title,
          clip(content, 1000));
    } catch (Exception error) {
      log.warn("需求消息失败：{}", demand.get("id"), error);
    }
  }

  private void insert(
      Long userId,
      String kind,
      String formKey,
      String demandId,
      String publicationId,
      Integer roundNo,
      String title,
      String content) {
    insert(userId, kind, formKey, demandId, publicationId, roundNo, null, title, content);
  }

  private void insert(
      Long userId,
      String kind,
      String formKey,
      String demandId,
      String publicationId,
      Integer roundNo,
      Timestamp dueAt,
      String title,
      String content) {
    insert(userId, kind, kind, formKey, demandId, publicationId, roundNo, dueAt, title, content);
  }

  /** 站内消息 kind 与钉钉推送事件 kind 分开传入，手动提醒落库为 REQUIRED_MANUAL、推送沿用 REQUIRED 通道。 */
  private void insert(
      Long userId,
      String kind,
      String eventKind,
      String formKey,
      String demandId,
      String publicationId,
      Integer roundNo,
      Timestamp dueAt,
      String title,
      String content) {
    if (userId == null) return;
    String noticeId = id();
    int rows =
        store.update(
            "INSERT INTO rm_demand_notice(id,user_id,kind,form_key,demand_id,publication_id,round_no,title,content)"
                + " VALUES(?,?,?,?,?,?,?,?,?)",
            noticeId,
            userId,
            kind,
            emptyToNull(formKey),
            emptyToNull(demandId),
            emptyToNull(publicationId),
            roundNo,
            clip(title, 200),
            clip(content, 1000));
    if (rows > 0 && publisher != null)
      publisher.publishEvent(
          new DemandNoticeCreatedEvent(
              noticeId,
              userId,
              eventKind,
              emptyToNull(formKey),
              emptyToNull(demandId),
              emptyToNull(publicationId),
              roundNo,
              null,
              clip(title, 200),
              clip(content, 1000),
              dueAt));
  }

  private void insertWithStep(
      Long userId,
      String kind,
      String formKey,
      String demandId,
      String publicationId,
      Integer roundNo,
      Integer stepNo,
      String title,
      String content) {
    if (userId == null) return;
    String noticeId = id();
    int rows =
        store.update(
            "INSERT INTO rm_demand_notice(id,user_id,kind,form_key,demand_id,publication_id,round_no,step_no,title,content)"
                + " VALUES(?,?,?,?,?,?,?,?,?,?)",
            noticeId,
            userId,
            kind,
            emptyToNull(formKey),
            emptyToNull(demandId),
            emptyToNull(publicationId),
            roundNo,
            stepNo,
            clip(title, 200),
            clip(content, 1000));
    if (rows > 0 && publisher != null)
      publisher.publishEvent(
          new DemandNoticeCreatedEvent(
              noticeId,
              userId,
              kind,
              emptyToNull(formKey),
              emptyToNull(demandId),
              emptyToNull(publicationId),
              roundNo,
              stepNo,
              clip(title, 200),
              clip(content, 1000),
              null));
  }

  /** 可见该收集单公示的用户：LOGIN 全员，SELECTED 取填报/经办/管理授权并集。 */
  private Set<Long> audience(Map<String, Object> form) {
    Set<Long> ids = new LinkedHashSet<>();
    String formKey = str(form.get("formKey"));
    if ("LOGIN".equals(str(form.get("visibility")))) {
      for (Map<String, Object> row :
          store.rows("SELECT id FROM ac_user WHERE deleted=FALSE")) add(ids, row.get("id"));
      return ids;
    }
    for (Map<String, Object> row :
        store.rows(
            "SELECT a.user_id FROM rm_demand_acl a JOIN ac_user u ON u.id=a.user_id AND u.deleted=FALSE"
                + " WHERE a.form_key=? AND (a.can_fill=TRUE OR a.can_handle=TRUE OR a.can_manage=TRUE)"
                + " UNION "
                + "SELECT DISTINCT ud.user_id FROM rm_demand_acl_dept ad "
                + "JOIN rm_demand_dept gd ON gd.dept_key=ad.dept_key AND gd.active=TRUE "
                + "JOIN rm_demand_dept pd ON pd.active=TRUE "
                + "JOIN rm_demand_user_dept ud ON ud.dept_key=pd.dept_key "
                + "JOIN ac_user u ON u.id=ud.user_id AND u.deleted=FALSE "
                + "WHERE ad.form_key=? AND (ad.can_fill=TRUE OR ad.can_handle=TRUE OR ad.can_manage=TRUE) "
                + "AND (pd.path=gd.path OR LOCATE(CONCAT(gd.path,'/'),pd.path)=1)",
            formKey,
            formKey))
      add(ids, row.get("userId"));
    return ids;
  }

  /** 该收集单的全部单据管理员（直授 + 部门授权含下级，视为在职）。 */
  public Set<Long> managers(String formKey) {
    Set<Long> ids = new LinkedHashSet<>();
    for (Map<String, Object> row :
        store.rows(
            "SELECT a.user_id FROM rm_demand_acl a JOIN ac_user u ON u.id=a.user_id AND u.deleted=FALSE"
                + " WHERE a.form_key=? AND a.can_manage=TRUE"
                + " UNION "
                + "SELECT DISTINCT ud.user_id FROM rm_demand_acl_dept ad "
                + "JOIN rm_demand_dept gd ON gd.dept_key=ad.dept_key AND gd.active=TRUE "
                + "JOIN rm_demand_dept pd ON pd.active=TRUE "
                + "JOIN rm_demand_user_dept ud ON ud.dept_key=pd.dept_key "
                + "JOIN ac_user u ON u.id=ud.user_id AND u.deleted=FALSE "
                + "WHERE ad.form_key=? AND ad.can_manage=TRUE "
                + "AND (pd.path=gd.path OR LOCATE(CONCAT(gd.path,'/'),pd.path)=1)",
            formKey,
            formKey))
      add(ids, row.get("userId"));
    return ids;
  }

  private ZoneId zone() {
    try {
      String value = properties.getZone();
      return ZoneId.of(value == null || value.isEmpty() ? "Asia/Shanghai" : value);
    } catch (Exception error) {
      return ZoneId.of("Asia/Shanghai");
    }
  }

  private void add(Set<Long> ids, Object value) {
    Long id = number(value);
    if (id != null) ids.add(id);
  }

  private static String emptyToNull(String value) {
    return value == null || value.trim().isEmpty() ? null : value;
  }

  private static String str(Object value) {
    return value == null ? "" : value.toString();
  }

  private static String clip(String value, int max) {
    String text = value == null ? "" : value.trim();
    return text.length() <= max ? text : text.substring(0, max);
  }
}
