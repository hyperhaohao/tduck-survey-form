package com.tduck.cloud.api.demand;

import static com.tduck.cloud.api.demand.DemandStore.*;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 经办人处理时限提醒：临期与超期各自每日一次，只通知经办人本人。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DemandDeadlineJob {
  private final DemandProperties properties;
  private final DemandStore store;
  private final DemandNotices notices;
  private final DemandAccess access;

  @Scheduled(
      cron = "${ruima.demand.deadline-cron:0 5 * * * *}",
      zone = "${ruima.demand.zone:Asia/Shanghai}")
  public void remindDeadlines() {
    if (!properties.isEnabled() || !properties.isDeadlineReminderEnabled()) return;
    try {
      int sent = run(LocalDateTime.now(zone()));
      if (sent > 0) log.info("经办人处理时限提醒已生成 {} 条", sent);
    } catch (Exception error) {
      log.warn("经办人处理时限提醒任务失败", error);
    }
  }

  /** 按指定时间执行，便于隔离测试；返回实际新增的消息条数。 */
  public int run(LocalDateTime now) {
    Timestamp current = Timestamp.valueOf(now);
    List<Map<String, Object>> rows =
        store.rows(
            "SELECT d.id,d.form_key,d.title,d.handler_id,d.due_at,d.due_warn_at"
                + " FROM rm_demand d"
                + " JOIN rm_demand_form c ON c.form_key=d.form_key"
                + " JOIN fm_user_form f ON f.form_key=d.form_key AND f.is_deleted=FALSE"
                + " WHERE d.handler_id IS NOT NULL AND d.due_at IS NOT NULL AND d.deleted_at IS NULL"
                + " AND d.decision='PENDING' AND d.approval_status IN ('NONE','APPROVED')"
                + " AND c.collect_only=FALSE AND c.handle_reminder_mode<>'NONE'"
                + " AND (d.extension_status IS NULL OR d.extension_status<>'PENDING')");
    int sent = 0;
    // 同一经办人在同一收集单的授权只校验一次，避免按需求逐行加载部门与授权表。
    Map<String, Boolean> usable = new HashMap<>();
    for (Map<String, Object> row : rows) {
      try {
        Timestamp due = DemandRounds.timestamp(row.get("dueAt"));
        if (due == null) continue;
        Long handlerId = number(row.get("handlerId"));
        if (handlerId == null) continue;
        String formKey = String.valueOf(row.get("formKey"));
        // 经办权限被撤销后不再向其发送时限信息。
        if (!usable.computeIfAbsent(
            handlerId + "|" + formKey, key -> access.table(formKey, handlerId))) continue;
        Timestamp warn = DemandRounds.timestamp(row.get("dueWarnAt"));
        if (!current.before(due)) {
          if (notices.deadlineReminder(
              row, handlerId, DemandNotices.HANDLER_OVERDUE, due, current)) sent++;
        } else if (warn != null && !current.before(warn)) {
          if (notices.deadlineReminder(row, handlerId, DemandNotices.HANDLER_DUE, due, current))
            sent++;
        }
      } catch (Exception error) {
        log.warn("单条处理时限提醒失败：{}", row.get("id"), error);
      }
    }
    return sent;
  }

  private ZoneId zone() {
    try {
      String value = properties.getZone();
      return ZoneId.of(value == null || value.isEmpty() ? "Asia/Shanghai" : value);
    } catch (Exception error) {
      return ZoneId.of("Asia/Shanghai");
    }
  }
}
