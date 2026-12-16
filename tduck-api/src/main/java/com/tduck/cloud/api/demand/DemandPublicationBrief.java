package com.tduck.cloud.api.demand;

import static com.tduck.cloud.api.demand.DemandStore.*;

import cn.hutool.ai.core.Message;
import cn.hutool.core.collection.CollUtil;
import com.tduck.cloud.ai.constant.MessageRoleConstants;
import com.tduck.cloud.ai.util.AiChatUtils;
import com.tduck.cloud.ai.vo.AiStreamEvent;
import com.tduck.cloud.common.exception.BaseException;
import com.tduck.cloud.form.service.UserFormItemService;
import com.tduck.cloud.form.vo.FormFieldVO;
import java.util.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

/** AI 简要公示：把整张工单的公示可见内容交给模型，深度思考后生成标题、摘要与正文。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DemandPublicationBrief {
  private static final String PROMPT = "form-prompt-publication.md";
  private static final int MAX_INPUT = 16000;

  private final DemandStore store;
  private final DemandAccess access;
  private final UserFormItemService fields;
  private final DemandFormFields formFields;
  private final DemandApproval approval;

  /** 生成简要公示的流式结果；仅本收集单单据管理员或全局管理员可用。 */
  public Flux<AiStreamEvent> stream(String demandId, Long userId, String requestId) {
    String input = input(demandId, userId);
    String prompt = AiChatUtils.getPromptContent(PROMPT);
    List<Message> messages =
        CollUtil.newArrayList(
            new Message(MessageRoleConstants.SYSTEM, prompt),
            new Message(MessageRoleConstants.USER, input));
    return AiChatUtils.createStreamEvents(messages, true, true, requestId, false);
  }

  /** 拼装交给模型的工单内容；只包含公开展示可见的内容，不含内部备注、草稿和操作记录。 */
  String input(String demandId, Long userId) {
    Map<String, Object> d =
        store.one("SELECT * FROM rm_demand WHERE id=? AND deleted_at IS NULL", demandId);
    if (d == null) throw new BaseException("需求不存在或无权访问", 403);
    String formKey = String.valueOf(d.get("formKey"));
    access.requireManage(formKey, userId);
    Map<String, Object> config = access.form(formKey);
    if (config != null && flag(config.get("collectOnly")))
      throw new BaseException("该收集单仅收集信息，无需回复或公示", 409);
    boolean anonymous = flag(d.get("anonymous"));
    Map<String, Object> raw =
        store.one("SELECT original_data FROM fm_user_form_data WHERE id=?", d.get("dataId"));
    Map<String, Object> original =
        raw == null ? new LinkedHashMap<>() : new LinkedHashMap<>(store.json(raw.get("originalData")));
    String formName = "";
    Map<String, Object> form =
        store.one("SELECT name FROM fm_user_form WHERE form_key=? AND is_deleted=FALSE", formKey);
    if (form != null && form.get("name") != null) formName = str(form.get("name"));

    StringBuilder text = new StringBuilder();
    text.append("【工单基本信息】\n");
    line(text, "需求编号", str(d.get("requestNo")));
    line(text, "需求标题", str(d.get("title")));
    line(text, "收集单", formName);
    line(text, "填报者", anonymous ? "匿名填报" : str(d.get("submitterName")));
    List<String> department = formFields.resolve(d.get("department"), original, anonymous);
    line(text, "填报人部门", department == null ? "" : String.join("、", department));
    line(text, "提报时间", str(d.get("createTime")));
    Long handlerId = number(d.get("handlerId"));
    line(text, "经办人", handlerId == null ? "待分派" : access.name(handlerId));

    List<FormFieldVO> fieldList = new ArrayList<>(fields.listFormFields(formKey));
    fieldList.removeIf(formFields::isDepartmentField);
    text.append("\n【填报内容】\n");
    String content = formFields.contentText(fieldList, original);
    text.append(content.isEmpty() ? "（无）" : content).append('\n');

    text.append("\n【处理结果】\n");
    line(text, "采纳结果", decisionLabel(d.get("decision")));
    line(text, "实施进度", progressLabel(d.get("progress")));
    line(text, "采纳说明", str(d.get("reason")));
    line(text, "完成说明", str(d.get("completion")));

    text.append("\n【处理进展】\n");
    List<Map<String, Object>> messages =
        store.rows(
            "SELECT author_name,kind,content,create_time FROM rm_demand_message WHERE demand_id=? AND kind IN ('REPLY','EVENT','FOLLOWUP') ORDER BY create_time,id",
            demandId);
    if (messages.isEmpty()) text.append("（暂无正式回复或进度更新）\n");
    for (Map<String, Object> item : messages)
      text.append('-')
          .append(str(item.get("createTime")))
          .append(' ')
          .append(str(item.get("authorName")))
          .append('（')
          .append(kindLabel(item.get("kind")))
          .append("）：")
          .append(str(item.get("content")))
          .append('\n');

    List<Map<String, Object>> steps = approval.steps(demandId);
    if (!steps.isEmpty()) {
      text.append("\n【审批记录】\n");
      for (Map<String, Object> step : steps) {
        List<String> names = new ArrayList<>();
        Object approvers = step.get("approvers");
        if (approvers instanceof List)
          for (Object item : (List<?>) approvers)
            if (item instanceof Map)
              names.add(str(((Map<?, ?>) item).get("name")));
        StringBuilder row = new StringBuilder();
        row.append("第")
            .append(str(step.get("stepNo")))
            .append("级 ")
            .append(str(step.get("deptName")))
            .append("（")
            .append(stepStatusLabel(step.get("status")))
            .append("）主管：")
            .append(names.isEmpty() ? "未指定" : String.join("、", names));
        if (!str(step.get("actedByName")).isEmpty())
          row.append("，处理人：").append(str(step.get("actedByName")));
        if (!str(step.get("comment")).isEmpty())
          row.append("，意见：").append(str(step.get("comment")));
        if (step.get("actedAt") != null) row.append("，时间：").append(str(step.get("actedAt")));
        text.append('-').append(row).append('\n');
      }
    }
    String result = redact(text.toString());
    return result.length() <= MAX_INPUT ? result : result.substring(0, MAX_INPUT);
  }

  private void line(StringBuilder text, String label, String value) {
    text.append(label).append('：').append(value == null || value.isEmpty() ? "—" : value).append('\n');
  }

  /** 不把附件下载地址发送给模型，仅保留文件名。 */
  private String redact(String text) {
    return text
        .replaceAll("[（(]\\s*https?://[^）)]*[）)]", "")
        .replaceAll("https?://\\S+", "")
        .trim();
  }

  private String kindLabel(Object kind) {
    String value = str(kind);
    return "REPLY".equals(value) ? "正式回复" : "FOLLOWUP".equals(value) ? "填报者追问" : "进度更新";
  }

  private String stepStatusLabel(Object status) {
    String value = str(status);
    switch (value) {
      case "APPROVED":
        return "已通过";
      case "REJECTED":
        return "已驳回";
      case "PENDING":
        return "待审批";
      case "SKIPPED":
        return "已跳过";
      default:
        return "未开始";
    }
  }

  private String decisionLabel(Object decision) {
    String value = str(decision);
    switch (value) {
      case "ACCEPTED":
        return "采纳";
      case "DEFERRED":
        return "暂缓";
      case "REJECTED":
        return "不采纳";
      default:
        return "待处理";
    }
  }

  private String progressLabel(Object progress) {
    String value = str(progress);
    switch (value) {
      case "COMPLETED":
        return "已完成";
      case "IN_PROGRESS":
        return "实施中";
      case "PLANNED":
        return "待实施";
      default:
        return "—";
    }
  }

  private String str(Object value) {
    return value == null ? "" : value.toString().trim();
  }
}
