package com.tduck.cloud.api.demand;

import static com.tduck.cloud.api.demand.DemandStore.*;

import cn.hutool.json.JSONUtil;
import com.tduck.cloud.common.exception.BaseException;
import com.tduck.cloud.form.entity.UserFormDataEntity;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 原提交事务内完成需求关联，不复制原填报正文。 */
@Service
@RequiredArgsConstructor
public class DemandSubmission {
  private final DemandStore store;
  private final DemandAccess access;
  private final DemandFormFields formFields;
  private final DemandNotices notices;
  private final DemandApproval approval;
  private final DemandPush push;
  /** 提交前验证权限并清除客户端伪造的身份和记录标识。 */
  public void before(UserFormDataEntity entity, Long userId, boolean backend) {
    if (access.form(entity.getFormKey()) == null) return;
    if (entity.getId() != null) throw new BaseException("新增需求不能指定记录标识");
    boolean anonymous = Boolean.TRUE.equals(entity.getDemandAnonymous());
    if (backend) {
      access.requireGlobalAdmin(userId);
      entity.setCreateBy(String.valueOf(userId));
    } else {
      access.requireFill(entity.getFormKey(), userId, anonymous);
      entity.setCreateBy(anonymous ? null : String.valueOf(userId));
    }
    if (anonymous) {
      entity.setCreateBy(null);
      entity.setWxOpenId(null);
      entity.setWxUserInfo(null);
      entity.setSubmitUa(null);
    }
    List<String> broken = formFields.brokenAttachments(entity.getOriginalData());
    if (!broken.isEmpty())
      throw new BaseException("附件未上传成功，请重新上传：" + String.join("、", broken), 409);
    entity.setUpdateBy(null);
  }
  /** 原表单保存成功后插入处理索引，匿名码只返回一次。 */
  public void after(
      UserFormDataEntity entity, Map<String, Object> result, Long userId, boolean backend) {
    if (access.form(entity.getFormKey()) == null) return;
    boolean anonymous = Boolean.TRUE.equals(entity.getDemandAnonymous());
    String queryCode = anonymous ? token() : null;
    String title = extractTitle(entity.getOriginalData());
    List<String> departments = formFields.snapshot(userId, anonymous);
    String departmentJson = JSONUtil.toJsonStr(departments);
    String departmentKeysJson = formFields.snapshotKeysJson(userId, anonymous);
    String submitterName = anonymous ? "匿名" : access.name(userId);
    Map<String, Object> inserted =
        insertDemand(
            entity.getFormKey(),
            String.valueOf(entity.getId()),
            anonymous ? null : userId,
            submitterName,
            anonymous,
            backend ? userId : null,
            queryCode == null ? null : hash(queryCode),
            departmentJson,
            departmentKeysJson,
            title);
    String demandId = str(inserted.get("id"));
    String requestNo = str(inserted.get("requestNo"));
    Map<String, Object> notice = new LinkedHashMap<>();
    notice.put("id", demandId);
    notice.put("formKey", entity.getFormKey());
    notice.put("title", title);
    notice.put("submitterId", anonymous ? null : userId);
    notice.put("submitterName", submitterName);
    notice.put("department", departmentJson);
    notice.put("createTime", new Timestamp(System.currentTimeMillis()));
    notice.put("requestNo", requestNo);
    notice.put("anonymous", anonymous);
    boolean approvalPending = !anonymous && approval.start(notice) != null;
    if (!approvalPending) notices.newDemand(notice);
    if (!anonymous && userId != null && push != null) {
      Map<String, Object> submittedForm = access.form(entity.getFormKey());
      Object round = submittedForm == null ? null : submittedForm.get("roundNo");
      int roundNo = round instanceof Number ? ((Number) round).intValue() : 0;
      push.completeRequired(userId, entity.getFormKey(), roundNo);
    }
    Map<String, Object> receipt = new LinkedHashMap<>();
    receipt.put("id", demandId);
    receipt.put("requestNo", requestNo);
    receipt.put("anonymous", anonymous);
    receipt.put("queryCode", queryCode);
    receipt.put("approvalPending", approvalPending);
    Map<String, Object> form = access.form(entity.getFormKey());
    String approvalMode =
        form == null
            ? DemandApproval.NONE
            : String.valueOf(form.getOrDefault("approvalMode", DemandApproval.NONE));
    if (!DemandApproval.DIRECT.equals(approvalMode)
        && !DemandApproval.HIERARCHY.equals(approvalMode))
      approvalMode =
          form != null && flag(form.get("requiresLeaderApproval"))
              ? DemandApproval.DIRECT
              : DemandApproval.NONE;
    receipt.put("approvalMode", approvalMode);
    result.put("demandReceipt", receipt);
  }

  /**
   * 写入需求处理索引；提交与管理员录入共用，调用方负责事务、权限与身份校验。
   *
   * @return id 与 requestNo
   */
  public Map<String, Object> insertDemand(
      String formKey,
      String dataId,
      Long submitterId,
      String submitterName,
      boolean anonymous,
      Long submittedBy,
      String queryHash,
      String departmentJson,
      String departmentKeysJson,
      String title) {
    String demandId = id();
    String requestNo =
        "REQ-"
            + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
            + "-"
            + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    store.update(
        "INSERT INTO rm_demand(id,data_id,form_key,request_no,title,submitter_id,submitter_name,anonymous,submitted_by,query_hash,department,department_keys) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
        demandId,
        dataId,
        formKey,
        requestNo,
        title,
        anonymous ? null : submitterId,
        submitterName,
        anonymous,
        submittedBy,
        queryHash,
        departmentJson,
        departmentKeysJson);
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("id", demandId);
    result.put("requestNo", requestNo);
    return result;
  }

  /** 原提交与管理员录入共用的标题兜底：取第一个非空字符串。 */
  public static String extractTitle(Map<String, Object> originalData) {
    String title = "需求反馈";
    if (originalData != null)
      for (Object value : originalData.values()) {
        if (value instanceof String && !value.toString().trim().isEmpty()) {
          title = value.toString().trim();
          break;
        }
      }
    if (title.length() > 200) title = title.substring(0, 200);
    return title;
  }

  private static String str(Object value) {
    return value == null ? "" : value.toString();
  }
}
