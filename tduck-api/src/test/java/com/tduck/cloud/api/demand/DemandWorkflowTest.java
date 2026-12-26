package com.tduck.cloud.api.demand;

import static com.tduck.cloud.api.demand.DemandStore.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tduck.cloud.account.entity.UserEntity;
import com.tduck.cloud.account.service.UserService;
import com.tduck.cloud.api.web.controller.UserFormController;
import com.tduck.cloud.common.exception.BaseException;
import com.tduck.cloud.form.entity.UserFormDataEntity;
import com.tduck.cloud.form.entity.UserFormItemEntity;
import com.tduck.cloud.form.entity.enums.FormItemTypeEnum;
import com.tduck.cloud.form.service.UserFormDataService;
import com.tduck.cloud.form.service.UserFormItemService;
import com.tduck.cloud.form.util.FormDataImportUtils;
import com.tduck.cloud.form.vo.FormFieldVO;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.mock.web.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.method.HandlerMethod;

/** 隔离数据库验证权限、闭环、通知、快照与并发；不访问生产数据。 */
class DemandWorkflowTest {
  JdbcTemplate jdbc;
  DemandStore store;
  DemandAccess access;
  DemandForms forms;
  DemandDepartments departments;
  DemandFormFields formFields;
  DemandWorkflow workflow;
  DemandExport export;
  DemandSubmission submission;
  DemandRounds rounds;
  DemandRequired required;
  DemandNotices notices;
  DemandApproval approval;
  DemandReminderJob reminders;
  DemandDeadlineJob deadlineJob;
  DemandEntry entry;
  DemandPublicationBrief brief;
  UserFormDataService dataService;
  DemandProperties properties;
  DemandPermissions permissions;
  UserService users;
  UserFormItemService fields;
  TransactionTemplate tx;

  @BeforeEach
  void setup() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL(
        "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000");
    jdbc = new JdbcTemplate(ds);
    store = new DemandStore(jdbc, new ObjectMapper());
    ScriptUtils.executeSqlScript(
        ds.getConnection(), new FileSystemResource("../doc/ruima-demand-schema.sql"));
    jdbc.execute(
        "CREATE TABLE ac_user(id BIGINT PRIMARY KEY,name VARCHAR(100),deleted BOOLEAN DEFAULT FALSE)");
    jdbc.execute(
        "CREATE TABLE fm_user_form(form_key VARCHAR(64) PRIMARY KEY,name VARCHAR(200),description VARCHAR(1000),status INT,is_deleted BOOLEAN DEFAULT FALSE,is_folder BOOLEAN DEFAULT FALSE,user_id BIGINT,create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
    jdbc.execute(
        "CREATE TABLE fm_user_form_data(id BIGINT PRIMARY KEY,form_key VARCHAR(64),original_data VARCHAR(10000))");
    jdbc.execute(
        "CREATE TABLE fm_user_form_item(form_key VARCHAR(64),form_item_id VARCHAR(64),type VARCHAR(25),label VARCHAR(255),is_display_type BOOLEAN DEFAULT FALSE,is_hide_type BOOLEAN DEFAULT FALSE,is_special_type BOOLEAN DEFAULT FALSE,show_label BOOLEAN DEFAULT FALSE,default_value VARCHAR(1000),required BOOLEAN DEFAULT FALSE,placeholder VARCHAR(255),sort BIGINT DEFAULT 0,span INT DEFAULT 24,scheme VARCHAR(10000),reg_list VARCHAR(10000))");
    jdbc.execute("CREATE TABLE fm_user_form_setting(form_key VARCHAR(64))");
    jdbc.execute("CREATE TABLE fm_user_form_theme(form_key VARCHAR(64))");
    jdbc.execute("CREATE TABLE fm_user_form_logic(form_key VARCHAR(64))");
    jdbc.execute("CREATE TABLE fm_user_form_auth(form_key VARCHAR(64))");
    for (long id : new long[] {1, 10, 20, 30, 40, 50, 60})
      jdbc.update("INSERT INTO ac_user(id,name) VALUES(?,?)", id, "人员" + id);
    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,is_deleted,is_folder,user_id) VALUES('A','需求征集','测试',2,FALSE,FALSE,1)");
    jdbc.update(
        "INSERT INTO rm_demand_form(form_key,visibility,allow_anonymous,published) VALUES('A','LOGIN',TRUE,TRUE)");
    jdbc.update(
        "INSERT INTO rm_demand_acl(form_key,user_id,can_fill,can_handle) VALUES('A',30,FALSE,TRUE),('A',40,FALSE,TRUE)");
    jdbc.update(
        "INSERT INTO rm_demand_acl(form_key,user_id,can_fill,can_handle,can_manage) VALUES('A',50,FALSE,FALSE,TRUE)");
    jdbc.update(
        "INSERT INTO rm_demand_dept(dept_key,name,parent_key,path,sort_no,active) VALUES"
            + "('R','总部',NULL,'/R',0,TRUE),('D1','技术部','R','/R/D1',1,TRUE),"
            + "('D2','研发组','D1','/R/D1/D2',2,TRUE),('D3','市场部','R','/R/D3',3,TRUE)");
    users = mock(UserService.class);
    when(users.getById(any()))
        .thenAnswer(
            i -> {
              UserEntity u = new UserEntity();
              u.setId(Long.valueOf(i.getArgument(0).toString()));
              u.setName("人员" + u.getId());
              u.setDeleted(false);
              return u;
            });
    properties = new DemandProperties();
    properties.setEnabled(true);
    permissions = new DemandPermissions(store, properties);
    rounds = new DemandRounds(store, properties);
    access = new DemandAccess(store, properties, users, permissions, rounds);
    DemandDingTalkProperties dingTalkProperties = new DemandDingTalkProperties();
    dingTalkProperties.setEnabled(false);
    DemandPushSettings pushSettings = new DemandPushSettings(store, properties, dingTalkProperties);
    DemandDingTalkClient dingTalkClient =
        new DemandDingTalkClient(dingTalkProperties, new com.fasterxml.jackson.databind.ObjectMapper());
    DemandDingTalkDirectory dingTalkDirectory =
        new DemandDingTalkDirectory(store, dingTalkClient, dingTalkProperties);
    DemandPush push =
        new DemandPush(store, pushSettings, dingTalkClient, dingTalkDirectory, dingTalkProperties);
    notices = new DemandNotices(store, access, properties, event -> {}, push);
    approval = new DemandApproval(store, access, notices, push);
    required = new DemandRequired(store, access, rounds, notices);
    formFields = new DemandFormFields(store);
    DemandColumnConfig columnConfig = new DemandColumnConfig(formFields);
    UserFormItemService formItems = mock(UserFormItemService.class);
    when(formItems.listFormFields(anyString())).thenReturn(Collections.emptyList());
    when(formItems.list(any())).thenReturn(entryItems());
    this.fields = formItems;
    dataService = mock(UserFormDataService.class);
    java.util.concurrent.atomic.AtomicLong dataIds =
        new java.util.concurrent.atomic.AtomicLong(9000);
    when(dataService.saveFormResult(any(UserFormDataEntity.class)))
        .thenAnswer(
            invocation -> {
              UserFormDataEntity entity = invocation.getArgument(0);
              long dataId = dataIds.incrementAndGet();
              entity.setId(dataId);
              jdbc.update(
                  "INSERT INTO fm_user_form_data(id,form_key,original_data) VALUES(?,?,?)",
                  dataId,
                  entity.getFormKey(),
                  new ObjectMapper().writeValueAsString(entity.getOriginalData()));
              Map<String, Object> result = new LinkedHashMap<>();
              result.put("id", dataId);
              return result;
            });
    FormDataImportUtils importUtils = new FormDataImportUtils(formItems, dataService);
    forms =
        new DemandForms(
            store,
            access,
            permissions,
            rounds,
            required,
            notices,
            columnConfig,
            formItems,
            formFields);
    departments = new DemandDepartments(store, access);
    workflow =
        new DemandWorkflow(store, access, formItems, formFields, notices, approval, columnConfig, properties);
    export = new DemandExport(workflow, formFields);
    brief = new DemandPublicationBrief(store, access, formItems, formFields, approval);
    submission = new DemandSubmission(store, access, formFields, notices, approval, push);
    entry =
        new DemandEntry(
            store,
            access,
            submission,
            new DemandEntryValues(importUtils),
            formFields,
            formItems,
            dataService,
            notices);
    reminders = new DemandReminderJob(properties, store, rounds, required, notices);
    deadlineJob = new DemandDeadlineJob(properties, store, notices, access);
    tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
  }

  private Map<String, Object> body(Object... pairs) {
    Map<String, Object> m = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) m.put(pairs[i].toString(), pairs[i + 1]);
    return m;
  }

  private List<UserFormItemEntity> entryItems() {
    List<Map<String, Object>> options = new ArrayList<>();
    options.add(body("label", "设备", "value", "1"));
    options.add(body("label", "安全", "value", "2"));
    Map<String, Object> config = new LinkedHashMap<>();
    config.put("optionsType", "0");
    config.put("options", options);
    Map<String, Object> scheme = new LinkedHashMap<>();
    scheme.put("config", config);
    return new ArrayList<>(
        Arrays.asList(
            entryItem("f1", "需求标题", FormItemTypeEnum.INPUT, true, 1L, null),
            entryItem("f2", "需求内容", FormItemTypeEnum.TEXTAREA, true, 2L, null),
            entryItem("f3", "类别", FormItemTypeEnum.RADIO, false, 3L, scheme)));
  }

  /** 含附件与图片题的夹具，单独使用，避免影响共享 entryItems 的字段数量断言。 */
  private List<UserFormItemEntity> uploadItems() {
    List<Map<String, Object>> options = new ArrayList<>();
    options.add(body("label", "设备", "value", "1"));
    options.add(body("label", "安全", "value", "2"));
    Map<String, Object> config = new LinkedHashMap<>();
    config.put("optionsType", "0");
    config.put("options", options);
    Map<String, Object> scheme = new LinkedHashMap<>();
    scheme.put("config", config);
    Map<String, Object> uploadScheme = new LinkedHashMap<>();
    uploadScheme.put("limit", 2);
    uploadScheme.put("accept", new ArrayList<>());
    uploadScheme.put("config", body("fileSize", 10, "sizeUnit", "MB", "buttonText", "点击上传"));
    Map<String, Object> imageScheme = new LinkedHashMap<>();
    imageScheme.put("limit", 1);
    imageScheme.put("accept", "image/*");
    imageScheme.put("config", body("fileSize", 5, "sizeUnit", "MB"));
    return new ArrayList<>(
        Arrays.asList(
            entryItem("f1", "需求标题", FormItemTypeEnum.INPUT, true, 1L, null),
            entryItem("f2", "需求内容", FormItemTypeEnum.TEXTAREA, true, 2L, null),
            entryItem("f3", "类别", FormItemTypeEnum.RADIO, false, 3L, scheme),
            entryItem("f4", "多选类别", FormItemTypeEnum.CHECKBOX, false, 4L, scheme),
            entryItem("f5", "附件", FormItemTypeEnum.UPLOAD, true, 5L, uploadScheme),
            entryItem("f6", "现场图片", FormItemTypeEnum.IMAGE_UPLOAD, false, 6L, imageScheme)));
  }

  private UserFormItemEntity entryItem(
      String id,
      String label,
      FormItemTypeEnum type,
      boolean required,
      Long sort,
      Map<String, Object> scheme) {    UserFormItemEntity item = new UserFormItemEntity();
    item.setFormKey("A");
    item.setFormItemId(id);
    item.setLabel(label);
    item.setType(type);
    item.setRequired(required);
    item.setSort(sort);
    item.setDisplayType(false);
    item.setHideType(false);
    item.setScheme(scheme);
    return item;
  }

  private void grant(long userId, String... capabilities) {
    for (String capability : capabilities)
      jdbc.update(
          "INSERT INTO rm_demand_permission(user_id,capability) VALUES(?,?)",
          userId,
          capability);
  }

  private String create(long dataId, Long userId, boolean anonymous) {
    return create("A", dataId, userId, anonymous);
  }

  private String create(String formKey, long dataId, Long userId, boolean anonymous) {
    UserFormDataEntity e = new UserFormDataEntity();
    e.setFormKey(formKey);
    e.setOriginalData(Collections.singletonMap("title", "改进建议" + dataId));
    e.setDemandAnonymous(anonymous);
    e.setCreateBy("伪造身份");
    submission.before(e, userId, false);
    e.setId(dataId);
    jdbc.update(
        "INSERT INTO fm_user_form_data(id,form_key,original_data) VALUES(?,?,?)",
        dataId,
        formKey,
        "{\"title\":\"改进建议\",\"attachment\":[{\"url\":\"http://storage.test/u/A/file.pdf\",\"name\":\"附件\"}]}");
    Map<String, Object> r = new LinkedHashMap<>();
    submission.after(e, r, userId, false);
    return ((Map<?, ?>) r.get("demandReceipt")).get("id").toString();
  }

  private void assignTo(String id, long user) {
    workflow.assign(
        id,
        user,
        number(store.one("SELECT revision FROM rm_demand WHERE id=?", id).get("revision")),
        1L);
  }

  private void outcome(
      String id, String decision, String progress, String reason, String completion) {
    Map<String, Object> d = store.one("SELECT revision FROM rm_demand WHERE id=?", id);
    workflow.outcome(
        id,
        body(
            "revision",
            d.get("revision"),
            "decision",
            decision,
            "progress",
            progress,
            "reason",
            reason,
            "completion",
            completion),
        30L);
  }

  private long revision(String id) {
    return number(store.one("SELECT revision FROM rm_demand WHERE id=?", id).get("revision"));
  }

  private XSSFWorkbook book(DemandExport.ExportFile file) throws Exception {
    return new XSSFWorkbook(new java.io.ByteArrayInputStream(file.bytes));
  }

  private String cell(Sheet sheet, int rowIndex, int column) {
    Row row = sheet.getRow(rowIndex);
    if (row == null) return "";
    Cell cell = row.getCell(column);
    return cell == null ? "" : cell.getStringCellValue();
  }

  private int header(Sheet sheet, String label) {
    Row row = sheet.getRow(0);
    if (row == null) return -1;
    for (int i = 0; i < row.getLastCellNum(); i++)
      if (label.equals(cell(sheet, 0, i))) return i;
    return -1;
  }

  private int rowCount(DemandExport.ExportFile file) throws Exception {
    try (XSSFWorkbook workbook = book(file)) {
      return workbook.getSheetAt(0).getLastRowNum();
    }
  }

  @Test
  void creatorDefaultsToManagerAndLastManagerIsProtected() {
    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,user_id) VALUES('B','设备改善','测试',2,20)");
    forms.configure(
        "B", body("visibility", "LOGIN", "allowAnonymous", false, "published", true), 1L);
    assertTrue(access.manage("B", 20L));
    List<Map<String, Object>> members = forms.members("B", 1L);
    assertEquals(1, members.size());
    assertTrue(flag(members.get(0).get("canManage")));
    // 旧前端不传 canManage 时保留原有管理权限。
    forms.member("B", 20L, body("canFill", true, "canHandle", true), 1L);
    assertTrue(flag(forms.members("B", 1L).get(0).get("canManage")));
    assertThrows(
        BaseException.class,
        () ->
            forms.member(
                "B", 20L, body("canFill", true, "canHandle", true, "canManage", false), 1L));
    forms.member("B", 30L, body("canManage", true), 1L);
    forms.member("B", 20L, body("canManage", false), 1L);
    assertFalse(access.manage("B", 20L));
    assertTrue(access.manage("B", 30L));
  }

  @Test
  void memberFlagsReturnBooleansForNumericJdbcValues() {
    Map<String, Object> numeric = new LinkedHashMap<>();
    numeric.put("canFill", 1);
    numeric.put("canHandle", 0);
    numeric.put("canManage", 1);
    Map<String, Object> bool = new LinkedHashMap<>();
    bool.put("canFill", Boolean.TRUE);
    bool.put("canHandle", Boolean.FALSE);
    bool.put("canManage", Boolean.TRUE);
    List<Map<String, Object>> rows = new ArrayList<>(Arrays.asList(numeric, bool));
    DemandForms.normalizeMemberFlags(rows);
    for (Map<String, Object> row : rows) {
      assertEquals(Boolean.TRUE, row.get("canFill"));
      assertEquals(Boolean.FALSE, row.get("canHandle"));
      assertEquals(Boolean.TRUE, row.get("canManage"));
    }
  }

  @Test
  void departmentGrantsApplyToMembersAndSubDepartments() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(40,'D2'),(60,'D3')");
    departments.save(
        "A", "D1", body("canFill", true, "canHandle", true, "canManage", true), 1L);
    assertTrue(access.effectiveGrants(40L).canFill("A"));
    assertTrue(access.effectiveGrants(40L).canHandle("A"));
    assertTrue(access.effectiveGrants(40L).canManage("A"));
    assertFalse(access.effectiveGrants(60L).canFill("A"));
    assertFalse(access.effectiveGrants(60L).canHandle("A"));
    assertTrue(access.handler("A", 40L));
    assertTrue(access.manage("A", 40L));
    assertTrue(access.table("A", 40L));
    // 30 有直接经办，但不在部门内，不会被部门授权覆盖。
    assertTrue(access.effectiveGrants(30L).canHandle("A"));
    assertFalse(access.effectiveGrants(30L).canFill("A"));
  }

  @Test
  void departmentFillControlsSelectedFormVisibility() {
    jdbc.update("UPDATE rm_demand_form SET visibility='SELECTED' WHERE form_key='A'");
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(40,'D2'),(60,'D3')");
    departments.save("A", "D1", body("canFill", true), 1L);
    assertTrue(access.visible(access.form("A"), 40L));
    assertFalse(access.visible(access.form("A"), 60L));
    assertTrue(access.effectiveGrants(40L).canFill("A"));
    assertFalse(access.effectiveGrants(60L).canFill("A"));
  }

  @Test
  void requiredDepartmentAlwaysFillable() {
    departments.save("A", "D1", body("required", true), 1L);
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_acl_dept WHERE form_key='A' AND dept_key='D1' AND required=TRUE AND can_fill=TRUE"));
  }

  @Test
  void departmentHandlersIncludeMembersOnce() {
    jdbc.update(
        "INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(40,'D2'),(50,'D2'),(60,'D3')");
    departments.save("A", "D1", body("canHandle", true), 1L);
    List<Map<String, Object>> handlers = forms.handlers("A", 1L);
    List<Long> ids = new ArrayList<>();
    for (Map<String, Object> handler : handlers) ids.add(number(handler.get("userId")));
    assertTrue(ids.contains(30L));
    assertTrue(ids.contains(40L));
    assertEquals(1, Collections.frequency(ids, 40L));
    assertTrue(ids.contains(50L));
    assertFalse(ids.contains(60L));
  }

  @Test
  void departmentManagerSatisfiesLastManagerRule() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(40,'D2')");
    departments.save("A", "D1", body("canManage", true), 1L);
    forms.member("A", 50L, body("canManage", false), 1L);
    assertFalse(access.manage("A", 50L));
    assertTrue(access.manage("A", 40L));
    assertThrows(BaseException.class, () -> departments.remove("A", "D1", 1L));
    forms.member("A", 30L, body("canManage", true), 1L);
    departments.remove("A", "D1", 1L);
    assertFalse(access.manage("A", 40L));
    assertTrue(access.manage("A", 30L));
  }

  @Test
  void memberRemovalProtectsLastManager() {
    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,user_id) VALUES('B','设备改善','测试',2,20)");
    forms.configure(
        "B", body("visibility", "LOGIN", "allowAnonymous", false, "published", true), 1L);
    BaseException error =
        assertThrows(BaseException.class, () -> forms.removeMember("B", 20L, 1L));
    assertTrue(error.getMessage().contains("至少保留一名有效单据管理员"));
    forms.member("B", 30L, body("canManage", true), 1L);
    forms.removeMember("B", 20L, 1L);
    List<Map<String, Object>> members = forms.members("B", 1L);
    assertEquals(1, members.size());
    assertEquals(30L, number(members.get(0).get("userId")));
  }

  @Test
  void memberRemovalDeletesGrantAndIsIdempotent() {
    forms.removeMember("A", 30L, 1L);
    List<Map<String, Object>> members = forms.members("A", 1L);
    assertFalse(members.stream().anyMatch(row -> number(row.get("userId")) == 30L));
    assertFalse(access.handler("A", 30L));
    forms.removeMember("A", 30L, 1L);
  }

  @Test
  void memberRemovalAllowsDepartmentManager() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(40,'D2')");
    departments.save("A", "D1", body("canManage", true), 1L);
    forms.removeMember("A", 50L, 1L);
    assertFalse(access.manage("A", 50L));
    assertTrue(access.manage("A", 40L));
  }

  @Test
  void memberRemovalMissingGrantIsNoop() {
    int before = forms.members("A", 1L).size();
    forms.removeMember("A", 10L, 1L);
    assertEquals(before, forms.members("A", 1L).size());
  }

  @Test
  void departmentManageGrantScopesConsoleAdminForms() {
    grant(60, DemandPermissions.FORM_MANAGE);
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(60,'D3')");
    departments.save("A", "D3", body("canManage", true), 1L);
    create(100, 10L, false);
    assertTrue(access.manage("A", 60L));
    assertEquals(1, forms.list(60L, true).size());
    assertEquals(
        1L, workflow.list(60L, "managed", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(1, workflow.summary(60L, "managed").size());
  }

  @Test
  void memberViewDeptScopeUsesSubmissionDepartmentSnapshot() throws Exception {
    jdbc.update("INSERT INTO ac_user(id,name) VALUES(70,'人员70')");
    jdbc.update(
        "INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(60,'D1'),(40,'D2'),(20,'D3'),(70,'D1')");
    String sameDept = create(1100, 60L, false);
    String subDept = create(1101, 40L, false);
    String otherDept = create(1102, 20L, false);
    jdbc.update("INSERT INTO rm_demand_acl(form_key,user_id,view_scope) VALUES('A',70,'DEPT')");
    Map<String, Object> page =
        workflow.list(70L, "managed", "all", "", "", "", "", "", "", "", 1, 20);
    assertEquals(2L, page.get("total"));
    List<String> ids = new ArrayList<>();
    for (Object row : (List<?>) page.get("rows"))
      ids.add(String.valueOf(((Map<?, ?>) row).get("id")));
    assertTrue(ids.contains(sameDept));
    assertTrue(ids.contains(subDept));
    assertFalse(ids.contains(otherDept));
    assertEquals(1, workflow.summary(70L, "managed").size());
    assertEquals(2, rowCount(export.requests(70L, "managed", "", "", "", "", "", "", "")));
    assertEquals(0L, workflow.list(70L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
    Map<String, Object> detail = workflow.detail(sameDept, 70L, null);
    assertFalse(flag(detail.get("canManage")));
    assertFalse(flag(detail.get("canHandle")));
    assertFalse(flag(detail.get("canViewTable")));
    assertThrows(
        BaseException.class, () -> workflow.assign(sameDept, 10L, revision(sameDept), 70L));
    assertThrows(
        BaseException.class,
        () ->
            workflow.outcome(
                sameDept,
                body(
                    "revision",
                    revision(sameDept),
                    "decision",
                    "ACCEPTED",
                    "progress",
                    "PLANNED",
                    "reason",
                    "采纳"),
                70L));
    assertThrows(
        BaseException.class, () -> workflow.reply(sameDept, "REPLY", "正式回复", 70L));
    assertThrows(
        BaseException.class, () -> workflow.deleteDemand(sameDept, revision(sameDept), 70L));
    assertThrows(
        BaseException.class, () -> workflow.detail(otherDept, 70L, null));
    Map<String, Object> capabilities = access.capabilities(70L);
    assertEquals(true, capabilities.get("viewAny"));
    assertEquals(false, capabilities.get("documentAccess"));
    assertTrue(access.ledger(70L));
  }

  @Test
  void viewScopeKeepsSnapshotAfterMemberMovesDepartment() {
    jdbc.update("INSERT INTO ac_user(id,name) VALUES(70,'人员70')");
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(70,'D1')");
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(60,'D1')");
    String history = create(1110, 60L, false);
    jdbc.update("DELETE FROM rm_demand_user_dept WHERE user_id=60 AND dept_key='D1'");
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(60,'D3')");
    jdbc.update("INSERT INTO rm_demand_acl(form_key,user_id,view_scope) VALUES('A',70,'DEPT')");
    assertEquals(
        1L, workflow.list(70L, "managed", "all", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(
        history,
        ((Map<?, ?>) ((List<?>) workflow.list(70L, "managed", "all", "", "", "", "", "", "", "", 1, 20)
                    .get("rows"))
                .get(0))
            .get("id")
            .toString());
    jdbc.update("INSERT INTO rm_demand_acl(form_key,user_id,view_scope) VALUES('A',20,'DEPT')");
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(20,'D3')");
    assertEquals(
        0L, workflow.list(20L, "managed", "all", "", "", "", "", "", "", "", 1, 20).get("total"));
  }

  @Test
  void memberViewAllScopeSeesWholeFormIncludingAnonymous() throws Exception {
    jdbc.update("INSERT INTO ac_user(id,name) VALUES(70,'人员70')");
    jdbc.update(
        "INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(60,'D1'),(20,'D3'),(70,'D1')");
    create(1120, 60L, false);
    create(1121, 20L, false);
    create(1122, null, true);
    jdbc.update("INSERT INTO rm_demand_acl(form_key,user_id,view_scope) VALUES('A',70,'ALL')");
    assertEquals(
        3L, workflow.list(70L, "managed", "all", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(3, rowCount(export.requests(70L, "managed", "", "", "", "", "", "", "")));
  }

  @Test
  void departmentViewGrantTargetsLeadersOrAllMembers() {
    jdbc.update("INSERT INTO ac_user(id,name) VALUES(70,'人员70')");
    jdbc.update(
        "INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(60,'D1'),(40,'D2'),(20,'D3'),(70,'D1')");
    jdbc.update("INSERT INTO rm_demand_dept_leader(dept_key,user_id) VALUES('D1',60),('D2',40)");
    create(1130, 60L, false);
    create(1131, 40L, false);
    create(1132, 20L, false);
    departments.save("A", "D1", body("viewScope", "DEPT", "viewLeaderOnly", true), 1L);
    assertEquals(
        2L, workflow.list(60L, "managed", "all", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(
        2L, workflow.list(40L, "managed", "all", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertThrows(
        BaseException.class,
        () -> workflow.list(70L, "managed", "all", "", "", "", "", "", "", "", 1, 20));
    assertEquals(false, access.capabilities(70L).get("viewAny"));
    departments.save("A", "D1", body("viewScope", "DEPT", "viewLeaderOnly", false), 1L);
    assertEquals(
        2L, workflow.list(70L, "managed", "all", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(true, access.capabilities(70L).get("viewAny"));
  }

  @Test
  void viewScopeIsSavedAndValidated() {
    jdbc.update("INSERT INTO ac_user(id,name) VALUES(70,'人员70')");
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(70,'D1')");
    forms.member("A", 70L, body("viewScope", "DEPT"), 1L);
    assertEquals(
        "DEPT",
        store.one("SELECT view_scope FROM rm_demand_acl WHERE form_key='A' AND user_id=70")
            .get("viewScope"));
    Object savedScope = null;
    for (Map<String, Object> row : forms.members("A", 1L))
      if ("70".equals(String.valueOf(row.get("userId")))) savedScope = row.get("viewScope");
    assertEquals("DEPT", savedScope);
    forms.member("A", 70L, body("viewScope", "BOGUS"), 1L);
    assertEquals(
        "NONE",
        store.one("SELECT view_scope FROM rm_demand_acl WHERE form_key='A' AND user_id=70")
            .get("viewScope"));
    departments.save("A", "D1", body("viewScope", "ALL", "viewLeaderOnly", false), 1L);
    Map<String, Object> row =
        store.one(
            "SELECT view_scope,view_leader_only FROM rm_demand_acl_dept WHERE form_key='A' AND dept_key='D1'");
    assertEquals("ALL", row.get("viewScope"));
    assertFalse(flag(row.get("viewLeaderOnly")));
  }

  @Test
  void leaderApprovalGrantsDepartmentSupervisorsDefaultReadOnlyView() throws Exception {
    jdbc.update(
        "INSERT INTO ac_user(id,name) VALUES(70,'主管70'),(80,'主管80'),(90,'主管90'),(100,'成员100'),(110,'成员110')");
    jdbc.update(
        "INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D1'),(60,'D2'),(110,'D3'),(100,'D1')");
    jdbc.update("INSERT INTO rm_demand_dept_leader(dept_key,user_id) VALUES('D1',70),('D3',90)");
    jdbc.update("UPDATE rm_demand_dept SET leader_id=80 WHERE dept_key='D2'");
    String d1History = create(1200, 10L, false);
    String d2Legacy = create(1201, 60L, false);
    String d3Sibling = create(1202, 110L, false);
    String anonymous = create(1203, null, true);
    assertFalse(access.ledger(70L));
    assertFalse(flag(access.capabilities(70L).get("viewAny")));
    assertThrows(BaseException.class, () -> listScope(70L, "ledger"));

    configureApprovalMode("DIRECT");
    assertTrue(flag(access.capabilities(70L).get("viewAny")));
    assertTrue(flag(access.capabilities(70L).get("ledger")));
    assertFalse(flag(access.capabilities(70L).get("manage")));
    assertFalse(flag(access.capabilities(70L).get("handler")));
    List<String> d1Ids = rowIds(listScope(70L, "ledger"));
    assertEquals(2, d1Ids.size());
    assertTrue(d1Ids.contains(d1History));
    assertTrue(d1Ids.contains(d2Legacy));
    assertFalse(d1Ids.contains(d3Sibling));
    assertFalse(d1Ids.contains(anonymous));
    assertEquals(2, listScope(70L, "managed").size());
    assertEquals(1, workflow.summary(70L, "ledger").size());
    assertEquals(2, rowCount(export.requests(70L, "ledger", "", "", "", "", "", "", "")));
    List<String> legacyIds = rowIds(listScope(80L, "ledger"));
    assertEquals(1, legacyIds.size());
    assertEquals(d2Legacy, legacyIds.get(0));
    List<String> siblingIds = rowIds(listScope(90L, "ledger"));
    assertEquals(1, siblingIds.size());
    assertEquals(d3Sibling, siblingIds.get(0));
    assertFalse(access.ledger(100L));
    assertThrows(BaseException.class, () -> listScope(100L, "ledger"));
    assertThrows(BaseException.class, () -> workflow.detail(d1History, 100L, null));

    Map<String, Object> detail = workflow.detail(d1History, 70L, null);
    assertEquals(d1History, str(detail.get("id")));
    assertFalse(flag(detail.get("canManage")));
    assertFalse(flag(detail.get("canHandle")));
    assertFalse(flag(detail.get("canViewTable")));
    assertThrows(BaseException.class, () -> assignAs(d1History, 30, 70));
    assertThrows(
        BaseException.class,
        () ->
            workflow.outcome(
                d1History,
                body(
                    "decision",
                    "ACCEPTED",
                    "progress",
                    "PLANNED",
                    "reason",
                    "采纳",
                    "revision",
                    revision(d1History)),
                70L));
    assertThrows(BaseException.class, () -> workflow.reply(d1History, "REPLY", "只读越权", 70L));
    assertThrows(
        BaseException.class, () -> workflow.deleteDemand(d1History, revision(d1History), 70L));

    assertEquals(
        0L, workflow.list(70L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertTrue(listView(70L, "involved", "pending").isEmpty());
    assertTrue(listView(70L, "involved", "handled").isEmpty());
    assertEquals(0L, number(access.capabilities(70L).get("approvalPending")));

    Map<String, Object> entered =
        entry.create(
            "A",
            body(
                "submitterId", 10,
                "values", body("f1", "加装照明", "f2", "车间照明不足")),
            50L);
    String d1Entered = str(entered.get("id"));
    String d1Pending = create(1204, 10L, false);
    assertEquals(
        "PENDING",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", d1Pending)
            .get("approvalStatus"));
    List<String> afterIds = rowIds(listScope(70L, "ledger"));
    assertEquals(4, afterIds.size());
    assertTrue(afterIds.contains(d1Entered));
    assertTrue(afterIds.contains(d1Pending));
    assertFalse(afterIds.contains(anonymous));
    assertEquals(1L, number(access.capabilities(70L).get("approvalPending")));
  }

  @Test
  void leaderApprovalSupervisorViewFollowsModeAndLeaderChanges() {
    jdbc.update(
        "INSERT INTO ac_user(id,name) VALUES(70,'主管70'),(80,'主管80'),(100,'查看者100'),(110,'成员110')");
    jdbc.update(
        "INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D1'),(60,'D2'),(110,'D3'),(100,'D1')");
    jdbc.update("INSERT INTO rm_demand_dept_leader(dept_key,user_id) VALUES('D1',70),('D2',80)");
    String d1 = create(1300, 10L, false);
    String d2 = create(1301, 60L, false);
    String d3 = create(1302, 110L, false);
    String anonymous = create(1303, null, true);

    configureApprovalMode("HIERARCHY");
    List<String> ids70 = rowIds(listScope(70L, "ledger"));
    assertEquals(2, ids70.size());
    assertTrue(ids70.contains(d1));
    assertTrue(ids70.contains(d2));
    assertFalse(ids70.contains(d3));
    assertFalse(ids70.contains(anonymous));
    List<String> ids80 = rowIds(listScope(80L, "ledger"));
    assertEquals(1, ids80.size());
    assertTrue(ids80.contains(d2));
    forms.member("A", 100L, body("viewScope", "ALL"), 1L);
    List<String> explicitAll = rowIds(listScope(100L, "ledger"));
    assertEquals(4, explicitAll.size());
    assertTrue(explicitAll.contains(anonymous));
    assertTrue(flag(access.capabilities(100L).get("viewAny")));
    forms.member("A", 70L, body("viewScope", "ALL"), 1L);
    assertEquals(4, listScope(70L, "ledger").size());
    forms.member("A", 70L, body("viewScope", "NONE"), 1L);
    assertEquals(2, listScope(70L, "ledger").size());

    configureApprovalMode("NONE");
    assertFalse(access.ledger(70L));
    assertFalse(flag(access.capabilities(70L).get("viewAny")));
    assertThrows(BaseException.class, () -> listScope(70L, "ledger"));
    assertFalse(access.ledger(80L));
    assertTrue(access.ledger(100L));
    assertEquals(4, listScope(100L, "ledger").size());

    configureApprovalMode("DIRECT");
    assertTrue(access.ledger(70L));
    assertEquals(2, listScope(70L, "ledger").size());
    jdbc.update("DELETE FROM rm_demand_dept_leader WHERE dept_key='D1' AND user_id=70");
    assertFalse(access.ledger(70L));
    jdbc.update("UPDATE rm_demand_dept SET leader_id=70 WHERE dept_key='D1'");
    assertTrue(access.ledger(70L));
    jdbc.update("UPDATE rm_demand_dept SET active=FALSE WHERE dept_key='D1'");
    assertFalse(access.ledger(70L));
    assertEquals(1, listScope(80L, "ledger").size());
  }

  @Test
  void departmentImportRebuildsPathsAndMemberships() {    Map<String, Object> root =
        body("key", "X", "name", "新总部", "parentKey", null, "sort", 0);
    Map<String, Object> child =
        body("key", "X1", "name", "新研发", "parentKey", "X", "sort", 1);
    Map<String, Object> byId = body("userId", 40L, "deptKeys", Arrays.asList("X1"));
    Map<String, Object> byName = body("userName", "人员50", "deptKeys", Arrays.asList("X"));
    Map<String, Object> payload =
        body(
            "replace",
            true,
            "departments",
            Arrays.asList(root, child),
            "members",
            Arrays.asList(byId, byName));
    Map<String, Object> result = departments.importTree(payload, 1L);
    assertEquals(2, result.get("departments"));
    assertEquals(2, result.get("memberships"));
    assertEquals(
        "/X/X1",
        store.one("SELECT path FROM rm_demand_dept WHERE dept_key='X1'").get("path"));
    assertFalse(flag(store.one("SELECT active FROM rm_demand_dept WHERE dept_key='D1'").get("active")));
    departments.save("A", "X", body("canFill", true), 1L);
    assertTrue(access.effectiveGrants(40L).canFill("A"));
    assertTrue(access.effectiveGrants(50L).canFill("A"));
    assertFalse(access.effectiveGrants(60L).canFill("A"));
    assertThrows(
        BaseException.class, () -> departments.save("A", "D1", body("canFill", true), 1L));
  }

  @Test
  void departmentRosterListsMembershipsAndUnassignedUsers() {
    jdbc.update(
        "INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(30,'D1'),(40,'D1'),(40,'D2'),(50,'D3')");
    jdbc.update("UPDATE rm_demand_dept SET active=FALSE WHERE dept_key='D3'");
    jdbc.update("INSERT INTO ac_user(id,name,deleted) VALUES(70,'已删除人员',TRUE)");
    List<Map<String, Object>> roster = departments.roster(1L);
    assertEquals(
        2,
        roster.stream()
            .filter(row -> "40".equals(String.valueOf(row.get("userId"))))
            .count());
    assertEquals(
        1,
        roster.stream()
            .filter(
                row -> "20".equals(String.valueOf(row.get("userId"))) && row.get("deptKey") == null)
            .count());
    assertEquals(
        1,
        roster.stream()
            .filter(
                row -> "50".equals(String.valueOf(row.get("userId"))) && row.get("deptKey") == null)
            .count());
    assertTrue(
        roster.stream().noneMatch(row -> "70".equals(String.valueOf(row.get("userId")))));
    assertThrows(BaseException.class, () -> departments.roster(30L));
  }

  @Test
  void departmentCrudMaintainsTreeAndMembers() {
    Map<String, Object> created =
        departments.create(body("name", "测试组", "parentKey", "D1", "sortNo", 9), 1L);
    String deptKey = String.valueOf(created.get("deptKey"));
    assertEquals("D1", created.get("parentKey"));
    assertTrue(String.valueOf(created.get("path")).startsWith("/R/D1/"));

    departments.update(deptKey, body("name", "测试二组"), 1L);
    assertEquals(
        "测试二组",
        store.one("SELECT name FROM rm_demand_dept WHERE dept_key=?", deptKey).get("name"));

    departments.update(deptKey, body("parentKey", "D2"), 1L);
    assertTrue(
        String.valueOf(
                store.one("SELECT path FROM rm_demand_dept WHERE dept_key=?", deptKey).get("path"))
            .startsWith("/R/D1/D2/"));
    assertThrows(
        BaseException.class, () -> departments.update("D1", body("parentKey", deptKey), 1L));
    assertThrows(
        BaseException.class,
        () -> departments.create(body("name", "测试二组", "parentKey", "D2"), 1L));

    departments.addMember(deptKey, 30L, 1L);
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_user_dept WHERE user_id=30 AND dept_key=?", deptKey));
    departments.removeMember(deptKey, 30L, 1L);
    assertEquals(
        0L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_user_dept WHERE user_id=30 AND dept_key=?", deptKey));

    departments.setUserDepartments(40L, body("deptKeys", Arrays.asList("D1", "D2")), 1L);
    assertEquals(2L, store.count("SELECT COUNT(*) FROM rm_demand_user_dept WHERE user_id=40"));
    departments.setUserDepartments(40L, body("deptKeys", Collections.emptyList()), 1L);
    assertEquals(0L, store.count("SELECT COUNT(*) FROM rm_demand_user_dept WHERE user_id=40"));

    departments.addMember(deptKey, 40L, 1L);
    assertThrows(BaseException.class, () -> departments.delete(deptKey, 1L));
    departments.removeMember(deptKey, 40L, 1L);
    departments.delete(deptKey, 1L);
    assertEquals(0L, store.count("SELECT COUNT(*) FROM rm_demand_dept WHERE dept_key=?", deptKey));
    assertThrows(BaseException.class, () -> departments.create(body("name", "无权限"), 30L));
  }

  @Test
  @SuppressWarnings("unchecked")
  void departmentSnapshotRecordedAndLegacyKeysFiltered() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D1'),(10,'D2')");
    String id = create(100, 10L, false);
    Map<String, Object> stored = store.one("SELECT department FROM rm_demand WHERE id=?", id);
    String snapshot = String.valueOf(stored.get("department"));
    assertTrue(snapshot.contains("总部 / 技术部"));
    assertTrue(snapshot.contains("总部 / 技术部 / 研发组"));
    Map<String, Object> detail = workflow.detail(id, 10L, null);
    List<String> departments = (List<String>) detail.get("department");
    assertTrue(departments.contains("总部 / 技术部"));
    assertTrue(departments.contains("总部 / 技术部 / 研发组"));
    assertTrue(((List<?>) detail.get("formFields")).isEmpty());

    jdbc.update(
        "UPDATE fm_user_form_data SET original_data=? WHERE id=100",
        "{\"title\":\"改进建议\",\"demandDept\":[\"旧部门\"],\"demandDeptlabel\":[\"旧部门\"]}");
    Map<String, Object> legacy = workflow.detail(id, 10L, null);
    Map<String, Object> original = (Map<String, Object>) legacy.get("originalData");
    assertFalse(original.containsKey("demandDept"));
    assertFalse(original.containsKey("demandDeptlabel"));
    assertEquals(departments, legacy.get("department"));

    String anonymous = create(101, 10L, true);
    Map<String, Object> anonymousRow =
        store.one("SELECT department FROM rm_demand WHERE id=?", anonymous);
    assertEquals("[\"无\"]", anonymousRow.get("department"));

    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,user_id) VALUES('C','新收集单','测试',2,1)");
    forms.configure(
        "C", body("visibility", "LOGIN", "allowAnonymous", false, "published", true), 1L);
    assertEquals(
        0L, store.count("SELECT COUNT(*) FROM fm_user_form_item WHERE form_key='C'"));

    UserFormDataEntity entity = new UserFormDataEntity();
    entity.setFormKey("A");
    Map<String, Object> originalData = new LinkedHashMap<>();
    originalData.put("title", "保持原样");
    entity.setOriginalData(originalData);
    entity.setDemandAnonymous(false);
    submission.before(entity, 10L, false);
    assertFalse(entity.getOriginalData().containsKey("demandDept"));
  }

  @Test
  void submissionRejectsUploadWithoutUrl() {
    UserFormDataEntity entity = new UserFormDataEntity();
    entity.setFormKey("A");
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("title", "附件测试");
    data.put("image_upload1", Collections.singletonList(body("name", "IMG_2151.jpeg")));
    entity.setOriginalData(data);
    entity.setDemandAnonymous(false);
    BaseException error =
        assertThrows(BaseException.class, () -> submission.before(entity, 10L, false));
    assertEquals(409, error.getCode());
    assertTrue(error.getMessage().contains("IMG_2151.jpeg"));

    data.put(
        "image_upload1",
        Collections.singletonList(
            body("name", "IMG_2151.jpeg", "url", "http://storage.test/u/A/IMG_2151.jpeg")));
    data.put("person", Collections.singletonMap("name", "张三"));
    submission.before(entity, 10L, false);

    Map<String, Object> nested = new LinkedHashMap<>();
    nested.put("title", "嵌套附件");
    nested.put(
        "sub_form1",
        Collections.singletonList(
            body("upload2", Collections.singletonList(body("name", "nested.jpg")))));
    entity.setOriginalData(nested);
    BaseException nestedError =
        assertThrows(BaseException.class, () -> submission.before(entity, 10L, false));
    assertTrue(nestedError.getMessage().contains("nested.jpg"));
  }

  @Test
  void outcomeRejectsPendingAndRequiresReason() {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    assertThrows(BaseException.class, () -> outcome(id, "PENDING", "NONE", "", ""));
    assertThrows(BaseException.class, () -> outcome(id, "ACCEPTED", "PLANNED", "", ""));
    assertThrows(BaseException.class, () -> outcome(id, "DEFERRED", "NONE", "", ""));
    outcome(id, "DEFERRED", "NONE", "暂缓说明", "");
    Map<String, Object> row =
        store.one("SELECT decision,progress,completion FROM rm_demand WHERE id=?", id);
    assertEquals("DEFERRED", row.get("decision"));
    assertEquals("NONE", row.get("progress"));
    assertEquals("", row.get("completion"));
  }

  @Test
  void managerDeletesDemandToRecycleBinAndRestoresIt() {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    outcome(id, "ACCEPTED", "PLANNED", "采纳说明", "");
    workflow.reply(id, "REPLY", "正式回复", 30L);
    workflow.publish(
        id,
        body("published", true, "version", 0, "title", "公示标题", "summary", "摘要", "content", "正文"),
        50L);
    String publicationId =
        String.valueOf(
            store.one("SELECT id FROM rm_demand_publication WHERE demand_id=?", id).get("id"));
    workflow.read("DEMAND", id, 99L, 10L);
    workflow.read("PUBLICATION", publicationId, 99L, 10L);
    long messages = store.count("SELECT COUNT(*) FROM rm_demand_message WHERE demand_id=?", id);
    long history =
        store.count("SELECT COUNT(*) FROM rm_demand_handler_history WHERE demand_id=?", id);
    long demandNotices =
        store.count("SELECT COUNT(*) FROM rm_demand_notice WHERE demand_id=?", id);
    assertTrue(messages > 0 && history > 0 && demandNotices > 0);

    workflow.deleteDemand(id, revision(id), 50L);
    Map<String, Object> deletedRow =
        store.one("SELECT deleted_at,deleted_by FROM rm_demand WHERE id=?", id);
    assertNotNull(deletedRow);
    assertNotNull(deletedRow.get("deletedAt"));
    assertEquals(50L, number(deletedRow.get("deletedBy")));
    assertEquals(1L, store.count("SELECT COUNT(*) FROM rm_demand WHERE id=?", id));
    assertEquals(messages, store.count("SELECT COUNT(*) FROM rm_demand_message WHERE demand_id=?", id));
    assertEquals(
        history, store.count("SELECT COUNT(*) FROM rm_demand_handler_history WHERE demand_id=?", id));
    assertEquals(
        demandNotices, store.count("SELECT COUNT(*) FROM rm_demand_notice WHERE demand_id=?", id));
    assertEquals(1L, store.count("SELECT COUNT(*) FROM rm_demand_publication WHERE demand_id=?", id));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_read WHERE object_type='DEMAND' AND object_id=?", id));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_read WHERE object_type='PUBLICATION' AND object_id=?",
            publicationId));
    assertEquals(1L, store.count("SELECT COUNT(*) FROM fm_user_form_data WHERE id=100"));

    assertThrows(BaseException.class, () -> workflow.demand(id, 50L, null, false));
    assertTrue(listScope(50L, "ledger").isEmpty());
    assertTrue(workflow.summary(50L, "ledger").isEmpty());
    assertTrue(
        workflow.publications(10L, false).stream()
            .noneMatch(row -> id.equals(String.valueOf(row.get("demandId")))));
    assertThrows(BaseException.class, () -> workflow.publication(publicationId, 10L));

    Map<String, Object> mine =
        workflow.deletedDemands(50L).stream()
            .filter(row -> id.equals(String.valueOf(row.get("id"))))
            .findFirst()
            .orElse(null);
    assertNotNull(mine);
    assertEquals(Boolean.TRUE, mine.get("canRestore"));
    assertEquals(Boolean.FALSE, mine.get("canPurge"));
    Map<String, Object> global =
        workflow.deletedDemands(1L).stream()
            .filter(row -> id.equals(String.valueOf(row.get("id"))))
            .findFirst()
            .orElse(null);
    assertNotNull(global);
    assertEquals(Boolean.TRUE, global.get("canPurge"));
    assertTrue(workflow.deletedDemands(30L).isEmpty());
    assertTrue(workflow.deletedDemands(10L).isEmpty());

    assertThrows(BaseException.class, () -> workflow.restoreDemand(id, 30L));
    assertThrows(BaseException.class, () -> workflow.purgeDemand(id, 50L));
    workflow.restoreDemand(id, 50L);
    assertNull(store.one("SELECT deleted_at FROM rm_demand WHERE id=?", id).get("deletedAt"));
    assertEquals(1, listScope(50L, "ledger").size());
    assertEquals(id, String.valueOf(workflow.detail(id, 50L, null).get("id")));
    assertEquals(publicationId, String.valueOf(workflow.publication(publicationId, 10L).get("id")));
    assertEquals(messages + 1, store.count("SELECT COUNT(*) FROM rm_demand_message WHERE demand_id=?", id));
    assertEquals(history, store.count("SELECT COUNT(*) FROM rm_demand_handler_history WHERE demand_id=?", id));
    assertEquals(0L, workflow.deletedDemands(1L).size());

    workflow.deleteDemand(id, revision(id), 50L);
    workflow.purgeDemand(id, 1L);
    assertNull(store.one("SELECT id FROM rm_demand WHERE id=?", id));
    assertEquals(0L, store.count("SELECT COUNT(*) FROM rm_demand_message WHERE demand_id=?", id));
    assertEquals(0L, store.count("SELECT COUNT(*) FROM rm_demand_publication WHERE demand_id=?", id));
    assertEquals(
        0L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_read WHERE object_type='DEMAND' AND object_id=?", id));
    assertEquals(
        0L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_read WHERE object_type='PUBLICATION' AND object_id=?",
            publicationId));
    assertEquals(
        0L, store.count("SELECT COUNT(*) FROM rm_demand_handler_history WHERE demand_id=?", id));
    assertEquals(0L, store.count("SELECT COUNT(*) FROM rm_demand_notice WHERE demand_id=?", id));
    assertEquals(1L, store.count("SELECT COUNT(*) FROM fm_user_form_data WHERE id=100"));
    assertThrows(BaseException.class, () -> workflow.restoreDemand(id, 1L));
    assertThrows(BaseException.class, () -> workflow.purgeDemand(id, 1L));
  }

  @Test
  void deleteDemandChecksPermissionAndRevision() {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    outcome(id, "ACCEPTED", "PLANNED", "采纳说明", "");
    long current = revision(id);
    assertThrows(BaseException.class, () -> workflow.deleteDemand(id, current, 30L));
    assertThrows(BaseException.class, () -> workflow.deleteDemand(id, current - 1, 50L));
    assertThrows(BaseException.class, () -> workflow.deleteDemand(id, current - 1, 1L));
    assertEquals(1L, store.count("SELECT COUNT(*) FROM rm_demand WHERE id=?", id));
    assertNull(store.one("SELECT deleted_at FROM rm_demand WHERE id=?", id).get("deletedAt"));
    assertThrows(BaseException.class, () -> workflow.purgeDemand(id, 1L));
    workflow.deleteDemand(id, current, 50L);
    assertEquals(1L, store.count("SELECT COUNT(*) FROM rm_demand WHERE id=?", id));
    assertNotNull(store.one("SELECT deleted_at FROM rm_demand WHERE id=?", id).get("deletedAt"));
    assertThrows(BaseException.class, () -> workflow.deleteDemand(id, current + 1, 50L));
    assertThrows(BaseException.class, () -> workflow.restoreDemand(id, 30L));
    workflow.restoreDemand(id, 1L);
    assertNull(store.one("SELECT deleted_at FROM rm_demand WHERE id=?", id).get("deletedAt"));

    String other = create(101, 10L, false);
    workflow.deleteDemand(other, revision(other), 1L);
    assertEquals(1L, store.count("SELECT COUNT(*) FROM rm_demand WHERE id=?", other));
    Map<String, Object> row = store.one("SELECT deleted_at,deleted_by FROM rm_demand WHERE id=?", other);
    assertNotNull(row.get("deletedAt"));
    assertEquals(1L, number(row.get("deletedBy")));
  }

  @Test
  void demandRecycleBinScopesByCollectionAndHidesDeletedCollection() {
    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,is_deleted,is_folder,user_id) VALUES('B','设备改善','测试',2,FALSE,FALSE,40)");
    jdbc.update(
        "INSERT INTO rm_demand_form(form_key,visibility,allow_anonymous,published) VALUES('B','LOGIN',TRUE,TRUE)");
    jdbc.update(
        "INSERT INTO rm_demand_acl(form_key,user_id,can_fill,can_handle,can_manage) VALUES('B',40,TRUE,FALSE,TRUE)");
    String dA = create(100, 10L, false);
    String dB = create("B", 101, 40L, false);
    workflow.deleteDemand(dA, revision(dA), 50L);
    workflow.deleteDemand(dB, revision(dB), 40L);

    assertEquals(2, workflow.deletedDemands(1L).size());
    assertTrue(
        workflow.deletedDemands(1L).stream().allMatch(row -> Boolean.TRUE.equals(row.get("canPurge"))));
    List<Map<String, Object>> managerA = workflow.deletedDemands(50L);
    assertEquals(1, managerA.size());
    assertEquals(dA, String.valueOf(managerA.get(0).get("id")));
    assertEquals(Boolean.FALSE, managerA.get(0).get("canPurge"));
    List<Map<String, Object>> managerB = workflow.deletedDemands(40L);
    assertEquals(1, managerB.size());
    assertEquals(dB, String.valueOf(managerB.get(0).get("id")));
    assertTrue(workflow.deletedDemands(30L).isEmpty());
    assertThrows(BaseException.class, () -> workflow.restoreDemand(dA, 40L));
    assertThrows(BaseException.class, () -> workflow.restoreDemand(dB, 50L));
    assertThrows(BaseException.class, () -> workflow.purgeDemand(dA, 40L));

    Map<String, Object> formA =
        forms.list(1L, true).stream()
            .filter(row -> "A".equals(String.valueOf(row.get("formKey"))))
            .findFirst()
            .orElseThrow(AssertionError::new);
    assertEquals(0L, number(formA.get("demandCount")));
    assertThrows(BaseException.class, () -> forms.purgeCollection("A", 1L));

    forms.deleteCollection("A", 50L);
    assertTrue(workflow.deletedDemands(50L).isEmpty());
    assertEquals(1, workflow.deletedDemands(1L).size());
    BaseException hidden =
        assertThrows(BaseException.class, () -> workflow.restoreDemand(dA, 50L));
    assertEquals(409, hidden.getCode());
    // 回收站中的软删需求仍计入保留数量，与 purgeCollection 的阻止条件一致。
    assertEquals(
        1L,
        number(
            forms.deletedForms(1L).stream()
                .filter(row -> "A".equals(String.valueOf(row.get("formKey"))))
                .findFirst()
                .orElseThrow(AssertionError::new)
                .get("demandCount")));
    forms.restoreCollection("A", 50L);
    assertEquals(2, workflow.deletedDemands(1L).size());
    assertEquals(1, workflow.deletedDemands(50L).size());
    workflow.restoreDemand(dA, 50L);
    workflow.restoreDemand(dB, 40L);
    assertEquals(1, listScope(50L, "ledger").size());
  }

  @Test
  void deletedDemandSummaryGroupsByManagedActiveCollection() {
    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,is_deleted,is_folder,user_id) VALUES('B','设备改善','测试',2,FALSE,FALSE,40)");
    jdbc.update(
        "INSERT INTO rm_demand_form(form_key,visibility,allow_anonymous,published) VALUES('B','LOGIN',TRUE,TRUE)");
    jdbc.update(
        "INSERT INTO rm_demand_acl(form_key,user_id,can_fill,can_handle,can_manage) VALUES('B',40,TRUE,FALSE,TRUE)");
    String a1 = create(100, 10L, false);
    String a2 = create(101, 10L, false);
    String b1 = create("B", 102, 40L, false);
    workflow.deleteDemand(a1, revision(a1), 50L);
    workflow.deleteDemand(a2, revision(a2), 50L);
    workflow.deleteDemand(b1, revision(b1), 40L);

    List<Map<String, Object>> global = workflow.deletedDemandSummary(1L);
    assertEquals(2, global.size());
    Map<String, Object> rowA =
        global.stream()
            .filter(row -> "A".equals(String.valueOf(row.get("formKey"))))
            .findFirst()
            .orElseThrow(AssertionError::new);
    Map<String, Object> rowB =
        global.stream()
            .filter(row -> "B".equals(String.valueOf(row.get("formKey"))))
            .findFirst()
            .orElseThrow(AssertionError::new);
    assertEquals("需求征集", rowA.get("formName"));
    assertEquals(2L, number(rowA.get("deletedCount")));
    assertNotNull(rowA.get("lastDeletedAt"));
    assertEquals("设备改善", rowB.get("formName"));
    assertEquals(1L, number(rowB.get("deletedCount")));

    List<Map<String, Object>> managerA = workflow.deletedDemandSummary(50L);
    assertEquals(1, managerA.size());
    assertEquals("A", managerA.get(0).get("formKey"));
    assertEquals(2L, number(managerA.get(0).get("deletedCount")));
    List<Map<String, Object>> managerB = workflow.deletedDemandSummary(40L);
    assertEquals(1, managerB.size());
    assertEquals("B", managerB.get(0).get("formKey"));
    assertTrue(workflow.deletedDemandSummary(30L).isEmpty());
    assertTrue(workflow.deletedDemandSummary(10L).isEmpty());

    forms.deleteCollection("B", 40L);
    assertEquals(1, workflow.deletedDemandSummary(1L).size());
    assertTrue(workflow.deletedDemandSummary(40L).isEmpty());
    BaseException hidden =
        assertThrows(
            BaseException.class,
            () ->
                workflow.deletedDemandPage(
                    40L, "B", "", "", "", "", "", 1, 20));
    assertEquals(409, hidden.getCode());
    forms.restoreCollection("B", 40L);
    assertEquals(2, workflow.deletedDemandSummary(1L).size());
    assertEquals(1, workflow.deletedDemandSummary(40L).size());
  }

  @Test
  @SuppressWarnings("unchecked")
  void deletedDemandPageSupportsLedgerFieldsFiltersAndPaging() {
    String accepted = create(200, 10L, false);
    assignTo(accepted, 30);
    outcome(accepted, "ACCEPTED", "IN_PROGRESS", "采纳说明", "");
    String pending = create(201, 10L, false);
    assignTo(pending, 30);
    workflow.reply(pending, "REPLY", "正式回复", 30L);
    String rejected = create(202, 10L, false);
    assignTo(rejected, 30);
    outcome(rejected, "REJECTED", "NONE", "不采纳", "");
    String approvalRejected = create(203, 10L, false);
    jdbc.update(
        "UPDATE rm_demand SET approval_status='REJECTED',decision='PENDING' WHERE id=?",
        approvalRejected);
    workflow.deleteDemand(accepted, revision(accepted), 50L);
    workflow.deleteDemand(pending, revision(pending), 1L);
    workflow.deleteDemand(rejected, revision(rejected), 50L);
    workflow.deleteDemand(approvalRejected, revision(approvalRejected), 50L);
    jdbc.update(
        "UPDATE rm_demand SET deleted_at=? WHERE id=?",
        Timestamp.valueOf("2026-12-01 10:00:00"),
        accepted);
    jdbc.update(
        "UPDATE rm_demand SET deleted_at=? WHERE id=?",
        Timestamp.valueOf("2026-12-03 10:00:00"),
        pending);
    jdbc.update(
        "UPDATE rm_demand SET deleted_at=? WHERE id=?",
        Timestamp.valueOf("2026-12-02 10:00:00"),
        rejected);
    jdbc.update(
        "UPDATE rm_demand SET deleted_at=? WHERE id=?",
        Timestamp.valueOf("2026-12-04 10:00:00"),
        approvalRejected);
    String acceptedTitle =
        String.valueOf(store.one("SELECT title FROM rm_demand WHERE id=?", accepted).get("title"));

    Map<String, Object> all =
        workflow.deletedDemandPage(50L, "A", "", "", "", "", "", 1, 20);
    assertEquals(4L, number(all.get("total")));
    List<Map<String, Object>> rows = (List<Map<String, Object>>) all.get("rows");
    assertEquals(
        Arrays.asList(approvalRejected, pending, rejected, accepted),
        Arrays.asList(
            String.valueOf(rows.get(0).get("id")),
            String.valueOf(rows.get(1).get("id")),
            String.valueOf(rows.get(2).get("id")),
            String.valueOf(rows.get(3).get("id"))));
    Map<String, Object> row =
        rows.stream()
            .filter(item -> accepted.equals(String.valueOf(item.get("id"))))
            .findFirst()
            .orElseThrow(AssertionError::new);
    assertEquals("A", row.get("formKey"));
    assertEquals("需求征集", row.get("formName"));
    assertEquals(acceptedTitle, row.get("title"));
    assertNotNull(row.get("requestNo"));
    assertEquals("人员10", row.get("submitterName"));
    assertEquals("人员30", row.get("handlerName"));
    assertEquals("人员50", row.get("deletedByName"));
    assertEquals("ACCEPTED", row.get("decision"));
    assertEquals("IN_PROGRESS", row.get("progress"));
    assertEquals(Boolean.FALSE, row.get("collectOnly"));
    assertNotNull(row.get("createTime"));
    assertNotNull(row.get("deletedAt"));
    assertNull(row.get("replyTime"));
    assertEquals("NONE", row.get("approvalStatus"));
    Map<String, Object> pendingRow =
        rows.stream()
            .filter(item -> pending.equals(String.valueOf(item.get("id"))))
            .findFirst()
            .orElseThrow(AssertionError::new);
    assertNotNull(pendingRow.get("replyTime"));
    Map<String, Object> approvalRejectedRow =
        rows.stream()
            .filter(item -> approvalRejected.equals(String.valueOf(item.get("id"))))
            .findFirst()
            .orElseThrow(AssertionError::new);
    assertEquals("REJECTED", approvalRejectedRow.get("approvalStatus"));
    assertTrue(row.containsKey("departmentText"));
    assertFalse(row.containsKey("department"));
    assertFalse(row.containsKey("anonymous"));
    assertEquals(Boolean.TRUE, row.get("canRestore"));
    assertEquals(Boolean.FALSE, row.get("canPurge"));

    Map<String, Object> global =
        workflow.deletedDemandPage(1L, "A", "", "", "", "", "", 1, 20);
    assertTrue(
        ((List<Map<String, Object>>) global.get("rows"))
            .stream().allMatch(item -> Boolean.TRUE.equals(item.get("canPurge"))));
    assertEquals(
        403,
        assertThrows(
                BaseException.class,
                () -> workflow.deletedDemandPage(40L, "A", "", "", "", "", "", 1, 20))
            .getCode());
    assertEquals(
        403,
        assertThrows(
                BaseException.class,
                () -> workflow.deletedDemandPage(10L, "A", "", "", "", "", "", 1, 20))
            .getCode());
    assertEquals(
        400,
        assertThrows(
                BaseException.class,
                () -> workflow.deletedDemandPage(1L, "", "", "", "", "", "", 1, 20))
            .getCode());
    assertEquals(
        404,
        assertThrows(
                BaseException.class,
                () -> workflow.deletedDemandPage(1L, "NOPE", "", "", "", "", "", 1, 20))
            .getCode());

    assertEquals(
        1L,
        number(workflow.deletedDemandPage(50L, "A", acceptedTitle, "", "", "", "", 1, 20).get("total")));
    assertEquals(
        1L,
        number(workflow.deletedDemandPage(50L, "A", "", "ACCEPTED", "", "", "", 1, 20).get("total")));
    Map<String, Object> pendingOnly =
        workflow.deletedDemandPage(50L, "A", "", "PENDING", "", "", "", 1, 20);
    assertEquals(1L, number(pendingOnly.get("total")));
    assertEquals(
        pending, String.valueOf(((List<Map<String, Object>>) pendingOnly.get("rows")).get(0).get("id")));
    Map<String, Object> approvalOnly =
        workflow.deletedDemandPage(50L, "A", "", "APPROVAL_REJECTED", "", "", "", 1, 20);
    assertEquals(1L, number(approvalOnly.get("total")));
    assertEquals(
        approvalRejected,
        String.valueOf(((List<Map<String, Object>>) approvalOnly.get("rows")).get(0).get("id")));
    assertEquals(
        1L,
        number(workflow.deletedDemandPage(50L, "A", "", "", "IN_PROGRESS", "", "", 1, 20).get("total")));
    Map<String, Object> inRange =
        workflow.deletedDemandPage(50L, "A", "", "", "", "2026-12-02", "2026-12-03", 1, 20);
    assertEquals(2L, number(inRange.get("total")));
    assertEquals(
        pending,
        String.valueOf(((List<Map<String, Object>>) inRange.get("rows")).get(0).get("id")));
    Map<String, Object> firstPage =
        workflow.deletedDemandPage(50L, "A", "", "", "", "", "", 1, 2);
    assertEquals(4L, number(firstPage.get("total")));
    assertEquals(2, ((List<Map<String, Object>>) firstPage.get("rows")).size());
    Map<String, Object> secondPage =
        workflow.deletedDemandPage(50L, "A", "", "", "", "", "", 2, 2);
    assertEquals(4L, number(secondPage.get("total")));
    assertEquals(
        accepted,
        String.valueOf(
            ((List<Map<String, Object>>) secondPage.get("rows")).get(1).get("id")));
    Map<String, Object> clamped =
        workflow.deletedDemandPage(50L, "A", "", "", "", "", "", 0, 0);
    assertEquals(4L, number(clamped.get("total")));
    assertEquals(1, ((List<Map<String, Object>>) clamped.get("rows")).size());
    Map<String, Object> maxSize =
        workflow.deletedDemandPage(50L, "A", "", "", "", "", "", 1, 1000);
    assertEquals(4, ((List<Map<String, Object>>) maxSize.get("rows")).size());
    Map<String, Object> hugePage =
        workflow.deletedDemandPage(50L, "A", "", "", "", "", "", 107374184, 20);
    assertEquals(4L, number(hugePage.get("total")));
    assertTrue(((List<Map<String, Object>>) hugePage.get("rows")).isEmpty());
    assertEquals(
        401,
        assertThrows(
                BaseException.class,
                () -> workflow.deletedDemandPage(null, "A", "", "", "", "", "", 1, 20))
            .getCode());
    assertEquals(
        401,
        assertThrows(BaseException.class, () -> workflow.deletedDemandSummary(null)).getCode());
    jdbc.update("UPDATE rm_demand_form SET collect_only=TRUE WHERE form_key='A'");
    Map<String, Object> collectOnly =
        workflow.deletedDemandPage(50L, "A", "", "", "", "", "", 1, 20);
    assertTrue(
        ((List<Map<String, Object>>) collectOnly.get("rows"))
            .stream().allMatch(item -> Boolean.TRUE.equals(item.get("collectOnly"))));
  }

  @Test
  void deletedDemandHiddenFromCountsNoticesRemindersApprovalAndRequired() {
    // 必填与匿名统计排除回收站中的需求。
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D1'),(20,'D2')");
    configureRound("SINGLE", null, in(3600000), false, "DEFAULT");
    saveRequired("USER", 20, "DEPT", "D1");
    String id = create(100, 10L, false);
    String anonymous = create(102, null, true);
    assertEquals(1L, number(((Map<String, Object>) required.settings("A", 1L).get("stats")).get("submitted")));
    assertEquals(1L, number(((Map<String, Object>) required.settings("A", 1L).get("stats")).get("anonymous")));

    assignTo(id, 30);
    Timestamp due = in(3600000);
    workflow.assign(id, 30L, due, revision(id), 1L);
    workflow.reply(id, "REPLY", "正式回复", 30L);
    workflow.publish(
        id,
        body("published", true, "version", 0, "title", "公示标题", "summary", "摘要", "content", "正文"),
        50L);
    assertTrue(notices.unread(10L) > 0);
    assertTrue(number(access.capabilities(10L).get("mineUnread")) > 0);
    assertTrue(number(access.capabilities(10L).get("publicationUnread")) > 0);
    assertEquals(1L, number(access.capabilities(30L).get("pending")));

    workflow.deleteDemand(id, revision(id), 50L);
    workflow.deleteDemand(anonymous, revision(anonymous), 1L);
    assertEquals(0L, number(access.capabilities(10L).get("mineUnread")));
    assertEquals(0L, number(access.capabilities(10L).get("publicationUnread")));
    assertEquals(0L, number(access.capabilities(10L).get("noticeUnread")));
    assertEquals(0L, number(access.capabilities(30L).get("pending")));
    assertEquals(0L, number(access.capabilities(50L).get("pending")));
    assertEquals(0L, notices.unread(10L));
    Map<String, Object> noticePage = notices.list(10L, "", false, 1, 20);
    assertEquals(0L, number(noticePage.get("total")));
    assertEquals(
        0L,
        deadlineJob.run(due.toLocalDateTime().plusHours(1)));
    assertEquals(
        0L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=? AND kind IN (?,?)",
            30L,
            DemandNotices.HANDLER_OVERDUE,
            DemandNotices.HANDLER_DUE));
    Map<String, Object> reqStats = (Map<String, Object>) required.settings("A", 1L).get("stats");
    assertEquals(0L, number(reqStats.get("submitted")));
    assertEquals(0L, number(reqStats.get("anonymous")));
    assertFalse(flag(required.employeeState("A", 20L).get("submitted")));

    workflow.restoreDemand(id, 50L);
    workflow.restoreDemand(anonymous, 1L);
    assertTrue(notices.unread(10L) > 0);
    assertEquals(1L, number(access.capabilities(30L).get("pending")));
    assertEquals(
        1L, number(((Map<String, Object>) required.settings("A", 1L).get("stats")).get("anonymous")));
  }

  @Test
  void deletedDemandCannotBeApproved() {
    setupLeader(10L, "D1", 20L);
    configureApprovalMode("DIRECT");
    String id = create(100, 10L, false);
    assertEquals(
        "PENDING",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
    workflow.deleteDemand(id, revision(id), 50L);
    long revision =
        number(store.one("SELECT revision FROM rm_demand WHERE id=?", id).get("revision"));
    BaseException error =
        assertThrows(
            BaseException.class,
            () -> approval.decide(id, body("revision", revision, "decision", "APPROVE"), 20L));
    assertEquals(403, error.getCode());
    assertEquals(
        "PENDING",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
  }

  @Test
  void formSortPersistsGlobalOrderAndNewFormFirst() {
    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,user_id) VALUES('B','B表单','测试',2,1),('C','C表单','测试',2,1)");
    jdbc.update(
        "INSERT INTO rm_demand_form(form_key,visibility,published,sort_no) VALUES('B','LOGIN',TRUE,2),('C','LOGIN',TRUE,3)");
    jdbc.update("UPDATE rm_demand_form SET sort_no=1 WHERE form_key='A'");
    forms.sort(body("formKeys", Arrays.asList("B", "A")), 1L);
    List<Map<String, Object>> rows =
        store.rows("SELECT form_key FROM rm_demand_form ORDER BY sort_no,form_key");
    assertEquals("B", rows.get(0).get("formKey"));
    assertEquals("A", rows.get(1).get("formKey"));
    assertEquals("C", rows.get(2).get("formKey"));
    assertThrows(BaseException.class, () -> forms.sort(body("formKeys", Arrays.asList("A")), 60L));
    grant(60, DemandPermissions.FORM_MANAGE);
    assertEquals(false, access.capabilities(60L).get("formSort"));
    assertThrows(BaseException.class, () -> forms.sort(body("formKeys", Arrays.asList("A")), 60L));
    grant(60, DemandPermissions.FORM_SORT);
    assertEquals(true, access.capabilities(1L).get("formSort"));
    assertEquals(true, access.capabilities(60L).get("formSort"));
    forms.sort(body("formKeys", Arrays.asList("A", "B")), 60L);
    List<Map<String, Object>> reordered =
        store.rows("SELECT form_key FROM rm_demand_form ORDER BY sort_no,form_key");
    assertEquals("A", reordered.get(0).get("formKey"));
    assertEquals("B", reordered.get(1).get("formKey"));
    assertEquals("C", reordered.get(2).get("formKey"));
    assertThrows(
        BaseException.class, () -> forms.sort(body("formKeys", Arrays.asList("A", "Z")), 1L));

    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,user_id) VALUES('D','D表单','测试',2,1)");
    forms.configure(
        "D", body("visibility", "LOGIN", "allowAnonymous", false, "published", true), 1L);
    List<Map<String, Object>> list = forms.list(1L, false);
    assertEquals("D", list.get(0).get("formKey"));
  }

  @Test
  void departmentGrantsDriveCapabilitiesAndPendingCounts() {
    create(100, 10L, false);
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(50,'D1')");
    departments.save("A", "D1", body("canManage", true), 1L);
    Map<String, Object> capabilities = access.capabilities(50L);
    assertEquals(true, capabilities.get("handler"));
    assertEquals(true, capabilities.get("manage"));
    assertEquals(1L, capabilities.get("pending"));
    assertEquals(
        1L, workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
  }

  @Test
  void managerPendingMatchesCapabilitiesAndSummary() {
    String id = create(100, 10L, false);
    assertEquals(
        1L, workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(
        0L, workflow.list(40L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(1L, access.capabilities(50L).get("pending"));
    List<Map<String, Object>> pending = workflow.summary(50L, "pending");
    assertEquals(1, pending.size());
    assertEquals(1L, ((Number) pending.get(0).get("pending")).longValue());
    assertTrue(flag(pending.get(0).get("canManage")));
    Map<String, Object> detail = workflow.detail(id, 50L, null);
    assertEquals(true, detail.get("canManage"));
    assertEquals(true, detail.get("canHandle"));
    assertEquals(true, detail.get("canAssign"));
    workflow.assign(id, 30L, revision(id), 50L);
    workflow.outcome(
        id,
        body(
            "revision",
            revision(id),
            "decision",
            "ACCEPTED",
            "progress",
            "PLANNED",
            "reason",
            "采纳说明",
            "completion",
            ""),
        50L);
    workflow.reply(id, "REPLY", "正式回复", 50L);
    workflow.publish(
        id,
        body("published", true, "version", 0),
        50L);
    // 公示只是公开工单，未办结时仍留在待我处理。
    assertEquals(1L, access.capabilities(50L).get("pending"));
    assertEquals(
        1L, workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(
        1L, workflow.list(50L, "table", "", "", "", "", "", "", "", 1, 20).get("total"));
    outcome(id, "ACCEPTED", "COMPLETED", "采纳说明", "完成说明");
    assertEquals(0L, access.capabilities(50L).get("pending"));
    assertEquals(
        0L, workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(2, forms.handlers("A", 50L).size());
    assertTrue(forms.members("A", 50L).stream().anyMatch(row -> number(row.get("userId")) == 50L));
    assertThrows(BaseException.class, () -> forms.handlers("A", 40L));
  }

  @Test
  void skipPublicationIsIdempotentAndBlocksPublished() {
    String id = create(100, 10L, false);
    long revision = revision(id);
    long publicVersion =
        number(
            store.one("SELECT public_version FROM rm_demand WHERE id=?", id).get("publicVersion"));
    Map<String, Object> first = workflow.skipPublication(id, revision, 50L);
    assertEquals(true, first.get("changed"));
    Map<String, Object> row =
        store.one("SELECT publication_skipped,revision,public_version FROM rm_demand WHERE id=?", id);
    assertTrue(flag(row.get("publicationSkipped")));
    assertEquals(revision + 1, number(row.get("revision")));
    assertEquals(publicVersion, number(row.get("publicVersion")));
    assertTrue(
        store.count(
                "SELECT COUNT(*) FROM rm_demand_message WHERE demand_id=? AND kind='AUDIT' AND content='选择不公示'",
                id)
            > 0);
    Map<String, Object> second = workflow.skipPublication(id, revision, 50L);
    assertEquals(false, second.get("changed"));
    assignTo(id, 30);
    outcome(id, "DEFERRED", "NONE", "暂缓说明", "");
    workflow.reply(id, "REPLY", "正式回复", 50L);
    workflow.publish(
        id,
        body("published", true, "version", 0, "title", "公示标题", "summary", "摘要", "content", "正文"),
        50L);
    assertFalse(
        flag(
            store.one("SELECT publication_skipped FROM rm_demand WHERE id=?", id)
                .get("publicationSkipped")));
    assertThrows(BaseException.class, () -> workflow.skipPublication(id, revision(id), 50L));
    workflow.publish(id, body("published", false, "version", 1), 50L);
    assertEquals(
        true, workflow.skipPublication(id, revision(id), 50L).get("changed"));
  }

  @Test
  void autoPublishMarksFullPublicationAndIsIdempotent() {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    long revision = revision(id);
    Map<String, Object> first = workflow.autoPublish(id, revision, 50L);
    assertEquals(true, first.get("published"));
    assertEquals(false, first.get("unchanged"));
    Map<String, Object> publication =
        store.one("SELECT * FROM rm_demand_publication WHERE demand_id=?", id);
    assertEquals("FULL", publication.get("mode"));
    assertEquals("改进建议100", publication.get("title"));
    assertEquals("", publication.get("summary"));
    assertEquals("", publication.get("content"));
    assertThrows(BaseException.class, () -> workflow.autoPublish(id, revision, 50L));
    Map<String, Object> second = workflow.autoPublish(id, revision(id), 50L);
    assertEquals(true, second.get("unchanged"));
    assertEquals(
        1L,
        number(
            store.one("SELECT version FROM rm_demand_publication WHERE demand_id=?", id)
                .get("version")));
    // 没有采纳结果也可公示完整工单。
    String empty = create(101, 10L, false);
    assertEquals(true, workflow.autoPublish(empty, revision(empty), 50L).get("published"));
    assertEquals(
        "FULL",
        store.one("SELECT mode FROM rm_demand_publication WHERE demand_id=?", empty).get("mode"));
  }

  @Test
  void publicationWorksWithoutDecisionAndKeepsPending() {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    Map<String, Object> publication = body("published", true, "version", 0);
    assertThrows(BaseException.class, () -> workflow.publish(id, publication, 30L));
    workflow.publish(id, publication, 50L);
    assertEquals(1, workflow.publications(20L, false).size());
    assertEquals("FULL", workflow.publications(20L, false).get(0).get("mode"));
    assertEquals(
        1L, workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
    outcome(id, "DEFERRED", "NONE", "暂缓说明", "");
    assertEquals(
        1L, workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
    outcome(id, "ACCEPTED", "COMPLETED", "采纳说明", "完成说明");
    assertEquals(
        0L, workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));

    // 部门主管审批中的需求也可公示。
    setupLeader(10L, "D1", 20L);
    configureApproval(true);
    String pending = create(9101, 10L, false);
    workflow.publish(pending, body("published", true, "version", 0), 50L);
    assertEquals(
        "PENDING",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", pending)
            .get("approvalStatus"));
    assertEquals(2, workflow.publications(20L, false).size());
  }

  @Test
  void exportRespectsScopeAndTruncates() throws Exception {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    outcome(id, "ACCEPTED", "PLANNED", "采纳说明", "");
    workflow.reply(id, "REPLY", "正式回复", 30L);
    workflow.reply(id, "NOTE", "内部备注不可导出", 30L);
    DemandExport.ExportFile file =
        export.requests(50L, "table", "", "", "", "", "", "", "");
    assertFalse(file.truncated);
    try (XSSFWorkbook workbook = book(file)) {
      Sheet sheet = workbook.getSheetAt(0);
      assertEquals(1, sheet.getLastRowNum());
      assertEquals("提报时间", cell(sheet, 0, 0));
      assertEquals("收集单", cell(sheet, 0, 1));
      assertEquals("填报者", cell(sheet, 0, 2));
      assertEquals("填报人部门", cell(sheet, 0, 3));
      int last = sheet.getRow(0).getLastCellNum() - 1;
      assertEquals("需求编号", cell(sheet, 0, last - 5));
      assertEquals("需求标题", cell(sheet, 0, last - 4));
      assertEquals("经办人", cell(sheet, 0, last - 3));
      assertEquals("采纳结果", cell(sheet, 0, last - 2));
      assertEquals("实施进度", cell(sheet, 0, last - 1));
      assertEquals("回复时间", cell(sheet, 0, last));
      assertEquals("需求征集", cell(sheet, 1, header(sheet, "收集单")));
      assertEquals("人员10", cell(sheet, 1, header(sheet, "填报者")));
      assertEquals("人员30", cell(sheet, 1, header(sheet, "经办人")));
      assertEquals("采纳", cell(sheet, 1, header(sheet, "采纳结果")));
      assertEquals("待实施", cell(sheet, 1, header(sheet, "实施进度")));
      for (int i = 0; i <= sheet.getLastRowNum(); i++)
        for (int j = 0; j < sheet.getRow(0).getLastCellNum(); j++)
          assertNotEquals("内部备注不可导出", cell(sheet, i, j));
    }
    assertEquals(1, rowCount(export.requests(10L, "mine", "", "", "", "", "", "", "")));
    assertEquals(0, rowCount(export.requests(20L, "mine", "", "", "", "", "", "", "")));
    assertEquals(1, rowCount(export.requests(30L, "pending", "", "", "", "", "", "", "")));
    create(101, 10L, false);
    Map<String, Object> limited =
        workflow.exportRows(50L, "table", "", "", "", "", "", "", "", 1);
    assertEquals(true, limited.get("truncated"));
    assertEquals(1, ((List<?>) limited.get("rows")).size());
  }

  @Test
  void exportRequestsIncludeFormAnswers() throws Exception {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D1')");
    create(100, 10L, false);
    jdbc.update(
        "UPDATE fm_user_form_data SET original_data=? WHERE id=100",
        "{\"title\":\"改进建议\",\"radio1795065047272\":1,"
            + "\"radio1795065047272label\":\"高\","
            + "\"attachment\":[{\"name\":\"附件.pdf\",\"url\":\"http://storage.test/u/A/file.pdf\"}],"
            + "\"legacyField\":\"旧值\"}");
    Map<String, Object> radioScheme =
        body(
            "typeId",
            "RADIO",
            "config",
            body(
                "options",
                Arrays.asList(
                    body("label", "高", "value", 1), body("label", "低", "value", 0))));
    when(fields.listFormFields("A"))
        .thenReturn(
            Arrays.asList(
                new FormFieldVO("title", "需求标题", "TEXT", null),
                new FormFieldVO("radio1795065047272label", "优先级", "RADIO", radioScheme),
                new FormFieldVO("attachment", "附件", "UPLOAD", null)));
    DemandExport.ExportFile file =
        export.requests(50L, "table", "", "", "", "A", "", "", "");
    try (XSSFWorkbook workbook = book(file)) {
      Sheet sheet = workbook.getSheetAt(0);
      int dept = header(sheet, "填报人部门");
      int title = header(sheet, "填报-需求标题");
      int radio = header(sheet, "填报-优先级");
      int attachment = header(sheet, "填报-附件");
      int other = header(sheet, "其他填报内容");
      int links = header(sheet, "附件");
      int last = sheet.getRow(0).getLastCellNum() - 1;
      assertEquals("提报时间", cell(sheet, 0, 0));
      assertEquals("收集单", cell(sheet, 0, 1));
      assertEquals("填报者", cell(sheet, 0, 2));
      assertEquals("填报人部门", cell(sheet, 0, 3));
      assertEquals("需求编号", cell(sheet, 0, last - 5));
      assertEquals("需求标题", cell(sheet, 0, last - 4));
      assertEquals("经办人", cell(sheet, 0, last - 3));
      assertEquals("采纳结果", cell(sheet, 0, last - 2));
      assertEquals("实施进度", cell(sheet, 0, last - 1));
      assertEquals("回复时间", cell(sheet, 0, last));
      assertTrue(header(sheet, "填报者") < dept);
      assertTrue(dept < title);
      assertTrue(other < header(sheet, "需求编号"));
      assertTrue(other < links);
      assertTrue(links < header(sheet, "需求编号"));
      assertTrue(dept >= 0 && title >= 0 && radio >= 0 && attachment >= 0 && other >= 0);
      assertEquals("总部 / 技术部", cell(sheet, 1, dept));
      assertEquals("改进建议", cell(sheet, 1, title));
      assertEquals("高", cell(sheet, 1, radio));
      assertTrue(cell(sheet, 1, attachment).contains("附件.pdf"));
      assertTrue(cell(sheet, 1, attachment).contains("http://storage.test/u/A/file.pdf"));
      assertTrue(cell(sheet, 1, links).contains("附件.pdf"));
      assertTrue(cell(sheet, 1, links).contains("http://storage.test/u/A/file.pdf"));
      assertTrue(cell(sheet, 1, other).contains("legacyField"));
      assertTrue(cell(sheet, 1, other).contains("旧值"));
    }
  }

  @Test
  void exportWithoutFormKeyUsesContentText() throws Exception {
    create(100, 10L, false);
    when(fields.listFormFields("A"))
        .thenReturn(
            Collections.singletonList(new FormFieldVO("title", "需求标题", "TEXT", null)));
    DemandExport.ExportFile file =
        export.requests(50L, "table", "", "", "", "", "", "", "");
    try (XSSFWorkbook workbook = book(file)) {
      Sheet sheet = workbook.getSheetAt(0);
      int content = header(sheet, "填报内容");
      int last = sheet.getRow(0).getLastCellNum() - 1;
      assertEquals(-1, header(sheet, "填报-需求标题"));
      assertEquals("提报时间", cell(sheet, 0, 0));
      assertEquals("收集单", cell(sheet, 0, 1));
      assertEquals("填报者", cell(sheet, 0, 2));
      assertEquals("填报人部门", cell(sheet, 0, 3));
      assertEquals("填报内容", cell(sheet, 0, 4));
      assertEquals("需求编号", cell(sheet, 0, last - 5));
      assertEquals("需求标题", cell(sheet, 0, last - 4));
      assertEquals("经办人", cell(sheet, 0, last - 3));
      assertEquals("采纳结果", cell(sheet, 0, last - 2));
      assertEquals("实施进度", cell(sheet, 0, last - 1));
      assertEquals("回复时间", cell(sheet, 0, last));
      assertTrue(content >= 0);
      assertTrue(header(sheet, "附件") > content);
      assertTrue(cell(sheet, 1, content).contains("需求标题：改进建议"));
    }
  }

  @Test
  void attachmentSummaryMarksBrokenUploads() {
    Map<String, Object> data = body("title", "附件测试");
    data.put("upload1", Collections.singletonList(body("name", "IMG_2151.jpeg")));
    data.put(
        "nested",
        Collections.singletonMap(
            "image_upload2",
            Collections.singletonList(
                body("name", "漫画图.png", "url", "http://storage.test/u/A/pic.png"))));
    String text = formFields.attachmentSummary(data);
    assertTrue(text.contains("IMG_2151.jpeg（未上传成功）"));
    assertTrue(text.contains("漫画图.png（http://storage.test/u/A/pic.png）"));
  }

  @Test
  void exportPublicationsRespectsAudienceAndFilters() throws Exception {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    outcome(id, "DEFERRED", "NONE", "暂缓说明", "");
    workflow.reply(id, "REPLY", "正式回复", 1L);
    workflow.publish(id, body("published", true, "version", 0), 1L);
    DemandExport.ExportFile file = export.publications(20L, "", "", "", "");
    try (XSSFWorkbook workbook = book(file)) {
      Sheet sheet = workbook.getSheetAt(0);
      assertEquals(1, sheet.getLastRowNum());
      assertEquals("改进建议100", cell(sheet, 1, 0));
      assertEquals("完整工单", cell(sheet, 1, 9));
    }
    assertEquals(0, rowCount(export.publications(20L, "B", "", "", "")));
    assertEquals(0, rowCount(export.publications(20L, "", "不存在", "", "")));
    assertEquals(0, rowCount(export.publications(20L, "", "", "2000-01-01", "2000-12-31")));
    assertEquals(1, rowCount(export.publications(20L, "A", "改进建议", "2000-01-01", "2099-12-31")));
    workflow.publish(id, body("published", false, "version", 1), 1L);
    assertEquals(0, rowCount(export.publications(20L, "", "", "", "")));
  }

  @Test
  void permissionUnionAndImmediateRevocation() {
    assertEquals(false, access.capabilities(null).get("manage"));
    assertFalse(access.globalAdmin(30L));
    assertFalse(access.consoleAdmin(30L));
    assertTrue(access.handler("A", 30L));
    assertTrue(access.visible(access.form("A"), 30L));
    forms.admin(30L, true, 1L);
    assertTrue(access.consoleAdmin(30L));
    assertFalse(access.globalAdmin(30L));
    assertTrue(access.handler("A", 30L));
    forms.admin(30L, false, 1L);
    forms.member("A", 30L, body("canFill", true, "canHandle", false), 1L);
    assertFalse(access.handler("A", 30L));
    assertTrue(access.visible(access.form("A"), 30L));
    assertFalse(access.consoleAdmin(30L));
    assertThrows(BaseException.class, () -> forms.admin(20L, true, 30L));
  }

  @Test
  void assignedAdminSeesOnlyManagedFormsAndCanCreate() {
    grant(60, DemandPermissions.FORM_MANAGE);
    assertTrue(access.consoleAdmin(60L));
    assertFalse(access.globalAdmin(60L));
    assertFalse(access.manage("A", 60L));
    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,user_id) VALUES('C','自建收集单','测试',0,60)");
    List<Map<String, Object>> rows = forms.list(60L, true);
    assertEquals(1, rows.size());
    assertEquals("C", rows.get(0).get("formKey"));
    assertThrows(
        BaseException.class,
        () -> forms.configure("A", body("visibility", "LOGIN", "allowAnonymous", false), 60L));
    assertThrows(BaseException.class, () -> forms.members("A", 60L));
    forms.configure("C", body("visibility", "LOGIN", "allowAnonymous", false), 60L);
    assertTrue(access.manage("C", 60L));
    assertEquals(1, forms.list(60L, true).size());
    forms.member("A", 60L, body("canManage", true), 1L);
    assertTrue(access.manage("A", 60L));
    assertEquals(2, forms.list(60L, true).size());
    assertEquals(4, forms.members("A", 60L).size());
    assertThrows(BaseException.class, () -> forms.admins(60L));
    assertThrows(BaseException.class, () -> forms.admin(20L, true, 60L));
    assertTrue(forms.users("", 60L).stream().anyMatch(u -> number(u.get("id")) == 60L));
  }

  @Test
  void managedScopeRequiresConsoleAndFiltersForms() throws Exception {
    grant(60, DemandPermissions.FORM_MANAGE);
    String id = create(100, 10L, false);
    assertEquals(
        0L, workflow.list(60L, "managed", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(0, workflow.summary(60L, "managed").size());
    assertThrows(
        BaseException.class,
        () -> workflow.list(30L, "managed", "", "", "", "", "", "", "", 1, 20));
    assertThrows(BaseException.class, () -> workflow.detail(id, 60L, null));
    forms.member("A", 60L, body("canManage", true), 1L);
    assertEquals(
        1L, workflow.list(60L, "managed", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(1, workflow.summary(60L, "managed").size());
    assertEquals(true, workflow.detail(id, 60L, null).get("canManage"));
    assertEquals(1, rowCount(export.requests(60L, "managed", "", "", "", "", "", "", "")));
    assertEquals(
        1L, workflow.list(1L, "managed", "", "", "", "", "", "", "", 1, 20).get("total"));
  }

  @Test
  void ledgerScopeIncludesOwnHandledDemandOnly() {
    String id = create(101, 10L, false);
    // 经办人有台账准入，但未分派前看不到任何需求。
    assertEquals(
        0L, workflow.list(30L, "ledger", "all", "", "", "", "", "", "", "", 1, 20).get("total"));
    assignTo(id, 30);
    assertEquals(
        1L, workflow.list(30L, "ledger", "all", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(1, workflow.summary(30L, "ledger").size());
    assertEquals(Boolean.TRUE, access.capabilities(30L).get("ledger"));
    // 无任何经办、管理或查看关系的账户不能进入台账。
    jdbc.update("INSERT INTO ac_user(id,name) VALUES(70,'人员70')");
    assertThrows(
        BaseException.class,
        () -> workflow.list(70L, "ledger", "all", "", "", "", "", "", "", "", 1, 20));
    // 查看授权可只读进入同一台账。
    jdbc.update("INSERT INTO rm_demand_acl(form_key,user_id,view_scope) VALUES('A',70,'ALL')");
    assertEquals(
        1L, workflow.list(70L, "ledger", "all", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(false, flag(workflow.detail(id, 70L, null).get("canManage")));
  }

  @Test
  void involvedScopeExcludesManagedHistoryWithoutAction() {
    String id = create(102, 10L, false);
    assignTo(id, 30);
    workflow.outcome(
        id,
        body(
            "decision",
            "REJECTED",
            "progress",
            "NONE",
            "reason",
            "不采纳",
            "revision",
            revision(id)),
        30L);
    // 50 只有管理授权且从未处理：已完结需求不再进入待我处理，但仍在台账。
    assertTrue(listScope(50L, "involved").isEmpty());
    assertEquals(1, listScope(50L, "ledger").size());
    // 经办人仍可在待我处理中追溯自己处理过的需求。
    assertEquals(1, listScope(30L, "involved").size());
  }

  @Test
  void involvedScopeTracksReassignedHandlerHistory() {
    String id = create(103, 10L, false);
    assignTo(id, 30);
    assignTo(id, 40);
    // 原经办人已不再是当前经办人，但仍在待我处理中可追溯；台账只认当前经办。
    assertEquals(1, listScope(30L, "involved").size());
    assertEquals(0, listScope(30L, "ledger").size());
    assertEquals(1, listScope(40L, "involved").size());
    // 办结后仍能追溯。
    workflow.outcome(
        id,
        body("decision", "REJECTED", "progress", "NONE", "reason", "不采纳", "revision", revision(id)),
        40L);
    assertEquals(1, listScope(30L, "involved").size());
    assertEquals(
        2L, store.count("SELECT COUNT(*) FROM rm_demand_handler_history WHERE demand_id=?", id));
    workflow.deleteDemand(id, revision(id), 1L);
    assertEquals(
        2L, store.count("SELECT COUNT(*) FROM rm_demand_handler_history WHERE demand_id=?", id));
    workflow.purgeDemand(id, 1L);
    assertEquals(
        0L, store.count("SELECT COUNT(*) FROM rm_demand_handler_history WHERE demand_id=?", id));
  }

  @Test
  void involvedScopeIncludesOutcomeEventAuthor() {
    String id = create(104, 10L, false);
    assignTo(id, 30);
    // 50 只更新处理结果（EVENT），既不是经办也不是审批人，仍应进入待我处理。
    workflow.outcome(
        id,
        body("decision", "REJECTED", "progress", "NONE", "reason", "不采纳", "revision", revision(id)),
        50L);
    assertEquals(1, listScope(50L, "involved").size());
    assertEquals(0, listScope(60L, "involved").size());
  }

  @Test
  void involvedViewSeparatesPendingFromHandled() {
    String open = create(105, 10L, false);
    assignTo(open, 30);
    String closed = create(106, 10L, false);
    assignTo(closed, 30);
    outcome(closed, "REJECTED", "NONE", "不采纳", "");
    // 待处理只留仍有待办的需求；已处理只取办结且我处理过的，两边不重叠。
    List<Map<String, Object>> pendingRows = listView(30L, "involved", "pending");
    List<Map<String, Object>> handledRows = listView(30L, "involved", "handled");
    assertEquals(1, pendingRows.size());
    assertEquals(open, str(pendingRows.get(0).get("id")));
    assertEquals(1, handledRows.size());
    assertEquals(closed, str(handledRows.get(0).get("id")));
    assertEquals(2, listView(30L, "involved", null).size());
    // 页签口径不扩大可见范围。
    assertTrue(listView(60L, "involved", "pending").isEmpty());
    assertTrue(listView(60L, "involved", "handled").isEmpty());
  }

  @Test
  void involvedViewKeepsApprovalPendingAndActedApart() {
    setupLeader(10L, "D1", 20L);
    configureApproval(true);
    String current = create(107, 10L, false);
    String approved = create(108, 10L, false);
    approval.decide(
        approved, body("decision", "APPROVE", "comment", "同意", "revision", revision(approved)), 20L);
    List<Map<String, Object>> pendingRows = listView(20L, "involved", "pending");
    assertEquals(1, pendingRows.size());
    assertEquals(current, str(pendingRows.get(0).get("id")));
    List<Map<String, Object>> handledRows = listView(20L, "involved", "handled");
    assertEquals(1, handledRows.size());
    assertEquals(approved, str(handledRows.get(0).get("id")));
  }

  @Test
  void managementExtensionOnlyGrantsConsoleManagers() {
    DemandManagementExtension extension = new DemandManagementExtension(access);
    grant(60, DemandPermissions.FORM_MANAGE);
    assertFalse(extension.canManage(60L, "A"));
    forms.member("A", 60L, body("canManage", true), 1L);
    assertTrue(extension.canManage(60L, "A"));
    assertFalse(extension.canManage(30L, "A"));
    assertTrue(extension.canManage(1L, "A"));
  }

  @Test
  void platformCapabilitiesGateAccessWithoutExpandingFormScope() {
    grant(60, DemandPermissions.FORM_MANAGE);
    assertTrue(access.documentManager(60L));
    assertFalse(access.userManager(60L));
    assertEquals(true, access.capabilities(60L).get("formManage"));
    assertEquals(false, access.capabilities(60L).get("org"));
    assertEquals(false, access.capabilities(60L).get("userManage"));

    assertTrue(access.documentManager(50L));
    assertFalse(access.capability(50L, DemandPermissions.FORM_MANAGE));
    assertFalse(access.userManager(50L));

    grant(40, DemandPermissions.ORG);
    assertTrue(access.documentManager(40L));
    assertTrue(access.capability(40L, DemandPermissions.ORG));
    assertFalse(access.capability(40L, DemandPermissions.FORM_MANAGE));
    assertThrows(
        BaseException.class,
        () -> forms.configure("A", body("visibility", "LOGIN", "allowAnonymous", false), 40L));

    grant(30, DemandPermissions.USER_MANAGE);
    assertTrue(access.userManager(30L));
    assertFalse(access.documentManager(30L));
  }

  @Test
  void documentManagerCanManageOwnFormWithoutCreate() throws Exception {
    assertFalse(forms.members("A", 50L).isEmpty());
    Map<String, Object> current = access.form("A");
    forms.configure(
        "A",
        body(
            "visibility",
            "LOGIN",
            "allowAnonymous",
            false,
            "revision",
            current.get("revision")),
        50L);
    forms.setVoided("A", true, 50L);
    forms.setVoided("A", false, 50L);
    assertFalse(access.capability(50L, DemandPermissions.FORM_MANAGE));

    DemandGuard guard = new DemandGuard(access);
    MockHttpServletRequest r = new MockHttpServletRequest();
    r.setServletPath("/user/form/create");
    r.setAttribute("userId", 50L);
    HandlerMethod method =
        new HandlerMethod(
            mock(UserFormController.class),
            UserFormController.class.getMethod(
                "createForm", com.tduck.cloud.form.entity.UserFormEntity.class, Long.class));
    assertThrows(
        BaseException.class, () -> guard.preHandle(r, new MockHttpServletResponse(), method));
  }

  @Test
  @SuppressWarnings("unchecked")
  void departmentSupportsMultipleLeadersAndLegacyFirst() {
    Map<String, Object> created =
        departments.create(
            body(
                "name",
                "多主管组",
                "parentKey",
                "D1",
                "leaderIds",
                Arrays.asList(20L, 30L)),
            1L);
    String deptKey = String.valueOf(created.get("deptKey"));
    assertEquals("20", String.valueOf(created.get("leaderId")));
    assertEquals(Arrays.asList("20", "30"), created.get("leaderIds"));
    assertEquals(2L, store.count("SELECT COUNT(*) FROM rm_demand_dept_leader WHERE dept_key=?", deptKey));

    departments.update(
        deptKey, body("name", "多主管组", "leaderIds", Arrays.asList(30L, 20L)), 1L);
    Map<String, Object> listed = null;
    for (Map<String, Object> row : departments.list(1L))
      if (deptKey.equals(String.valueOf(row.get("deptKey")))) listed = row;
    assertNotNull(listed);
    assertEquals(Arrays.asList("30", "20"), listed.get("leaderIds"));
    assertEquals("30", String.valueOf(listed.get("leaderId")));
    assertEquals("人员30", ((List<Map<String, Object>>) listed.get("leaders")).get(0).get("name"));

    departments.removeMember(deptKey, 20L, 1L);
    departments.removeMember(deptKey, 30L, 1L);
    departments.delete(deptKey, 1L);
    assertEquals(
        0L, store.count("SELECT COUNT(*) FROM rm_demand_dept_leader WHERE dept_key=?", deptKey));
  }

  @Test
  void departmentLeaderStoredAndValidated() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(40,'D1')");
    Map<String, Object> created =
        departments.create(body("name", "新部门", "parentKey", "R", "leaderId", 30L), 1L);
    assertEquals("30", String.valueOf(created.get("leaderId")));
    assertEquals("人员30", created.get("leaderName"));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_user_dept WHERE user_id=30 AND dept_key=?",
            created.get("deptKey")));

    departments.update("D1", body("leaderId", 40L), 1L);
    Map<String, Object> row =
        store.one(
            "SELECT d.leader_id,u.name AS leader_name FROM rm_demand_dept d "
                + "LEFT JOIN ac_user u ON u.id=d.leader_id WHERE d.dept_key='D1'");
    assertEquals("40", String.valueOf(row.get("leaderId")));
    assertEquals("人员40", row.get("leaderName"));

    assertThrows(BaseException.class, () -> departments.update("D1", body("leaderId", 30L), 1L));
    assertThrows(
        BaseException.class, () -> departments.create(body("name", "无权限部门"), 60L));
    grant(60, DemandPermissions.ORG);
    assertNotNull(departments.create(body("name", "组织部门"), 60L));
  }

  @Test
  void userManageCapabilityGatesUserManagerOnly() {
    assertFalse(access.userManager(60L));
    grant(60, DemandPermissions.USER_MANAGE);
    assertTrue(access.userManager(60L));
    assertFalse(access.documentManager(60L));
    Map<String, Object> capabilities = access.capabilities(60L);
    assertEquals(true, capabilities.get("userManage"));
    assertEquals(false, capabilities.get("documentAccess"));
  }

  @Test
  void permissionReplaceValidatesAndMirrorsLegacyTable() {
    permissions.replace(
        60L, Arrays.asList(DemandPermissions.FORM_MANAGE, DemandPermissions.ORG), 1L);
    assertTrue(access.capability(60L, DemandPermissions.FORM_MANAGE));
    assertTrue(access.capability(60L, DemandPermissions.ORG));
    assertEquals(
        1L, store.count("SELECT COUNT(*) FROM rm_demand_admin WHERE user_id=60"));

    assertThrows(
        BaseException.class,
        () -> permissions.replace(60L, Collections.singletonList("global.admin"), 1L));
    assertTrue(access.capability(60L, DemandPermissions.FORM_MANAGE));

    permissions.replace(60L, Collections.emptyList(), 1L);
    assertFalse(access.capability(60L, DemandPermissions.FORM_MANAGE));
    assertFalse(access.capability(60L, DemandPermissions.ORG));
    assertEquals(
        0L, store.count("SELECT COUNT(*) FROM rm_demand_admin WHERE user_id=60"));

    permissions.replace(60L, Collections.singletonList(DemandPermissions.FORM_SORT), 1L);
    assertTrue(access.capability(60L, DemandPermissions.FORM_SORT));
    assertEquals(true, access.capabilities(60L).get("formSort"));
    assertFalse(access.documentManager(60L));
  }

  @Test
  void legacyRoleEndpointKeepsOtherCapabilities() {
    permissions.replace(60L, Collections.singletonList(DemandPermissions.ORG), 1L);
    forms.admin(60L, true, 1L);
    assertTrue(access.capability(60L, DemandPermissions.FORM_MANAGE));
    assertTrue(access.capability(60L, DemandPermissions.ORG));
    assertTrue(
        forms.admins(1L).stream()
            .anyMatch(row -> "60".equals(String.valueOf(row.get("userId")))));

    forms.admin(60L, false, 1L);
    assertFalse(access.capability(60L, DemandPermissions.FORM_MANAGE));
    assertFalse(access.capability(60L, DemandPermissions.ORG));
  }

  @Test
  void permissionMatrixListsDefinitionsAndUsers() {
    permissions.replace(
        60L, Arrays.asList(DemandPermissions.FORM_MANAGE, DemandPermissions.USER_MANAGE), 1L);
    Map<String, Object> matrix = forms.permissionMatrix(1L);
    assertEquals(3, ((List<?>) matrix.get("capabilities")).size());
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> definitions =
        (List<Map<String, Object>>) matrix.get("capabilities");
    assertTrue(
        definitions.stream()
            .anyMatch(row -> DemandPermissions.FORM_SORT.equals(row.get("key"))));
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> globalOnly =
        (List<Map<String, Object>>) matrix.get("globalOnly");
    assertFalse(
        globalOnly.stream()
            .anyMatch(row -> DemandPermissions.FORM_SORT.equals(row.get("key"))));
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> users = (List<Map<String, Object>>) matrix.get("users");
    assertTrue(users.stream().anyMatch(row -> "60".equals(String.valueOf(row.get("userId")))));
    assertThrows(BaseException.class, () -> forms.permissionMatrix(60L));
  }

  @Test
  void legacyAdminMigrationCopiesFormManageOnlyAndIsIdempotent() throws Exception {
    jdbc.update("INSERT INTO rm_demand_admin(user_id) VALUES(60)");
    for (int i = 0; i < 2; i++)
      ScriptUtils.executeSqlScript(
          jdbc.getDataSource().getConnection(),
          new FileSystemResource("../doc/ruima-demand-migration-20261125-capability.sql"));
    assertTrue(access.capability(60L, DemandPermissions.FORM_MANAGE));
    assertFalse(access.capability(60L, DemandPermissions.ORG));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_permission WHERE user_id=60 AND capability='form.manage'"));
  }

  @Test
  void anonymousAndLoginPoliciesCannotBeBypassed() {
    assertThrows(BaseException.class, () -> access.requireFill("A", null, false));
    access.requireFill("A", null, true);
    jdbc.update(
        "UPDATE rm_demand_form SET visibility='SELECTED',allow_anonymous=TRUE WHERE form_key='A'");
    assertThrows(BaseException.class, () -> access.requireFill("A", null, true));
    assertThrows(BaseException.class, () -> access.requireFill("A", 10L, false));
    forms.member("A", 10L, body("canFill", true, "canHandle", false), 1L);
    access.requireFill("A", 10L, false);
    assertThrows(
        BaseException.class,
        () -> forms.configure("A", body("visibility", "SELECTED", "allowAnonymous", true), 1L));
    Map<String, Object> gate = forms.info("A", null);
    assertEquals(false, gate.get("allowAnonymous"));
    assertFalse(gate.containsKey("summary"));
  }

  @Test
  void voidedCollectionStopsFillingAndRestores() {    grant(60, DemandPermissions.FORM_MANAGE);
    forms.member("A", 60L, body("canManage", true), 1L);
    assertThrows(BaseException.class, () -> forms.setVoided("A", true, 30L));
    forms.setVoided("A", true, 60L);
    assertTrue(flag(forms.list(60L, true).get(0).get("voided")));
    assertEquals(0, forms.list(null, false).size());
    assertThrows(BaseException.class, () -> access.requireFill("A", 10L, false));
    assertThrows(BaseException.class, () -> access.requireFill("A", null, true));
    assertEquals(false, forms.info("A", null).get("allowAnonymous"));
    forms.setVoided("A", false, 60L);
    access.requireFill("A", null, true);
    assertEquals(1, forms.list(null, false).size());
  }

  @Test
  void globalAdminDeletesRestoresAndPurgesCollections() {
    grant(60, DemandPermissions.FORM_MANAGE);
    create(100, 10L, false);
    assertEquals(1L, store.count("SELECT COUNT(*) FROM rm_demand WHERE form_key='A'"));
    Map<String, Object> deleted = forms.deleteCollection("A", 1L);
    assertEquals(1L, number(deleted.get("demandCount")));
    assertEquals(1L, number(deleted.get("dataCount")));
    assertTrue(
        store.count("SELECT COUNT(*) FROM fm_user_form WHERE form_key='A' AND is_deleted=TRUE")
            == 1);
    assertEquals(0, forms.list(null, false).size());
    assertThrows(BaseException.class, () -> access.requireFill("A", 10L, false));
    assertEquals(true, forms.info("A", null).get("deleted"));
    assertEquals(1, forms.deletedForms(1L).size());
    assertEquals(1L, number(forms.deletedForms(1L).get(0).get("demandCount")));
    assertEquals(Boolean.TRUE, forms.deletedForms(1L).get(0).get("canRestore"));
    assertEquals(Boolean.TRUE, forms.deletedForms(1L).get(0).get("canPurge"));
    // 单据管理员仅看到可管理的已删除收集单且不可彻底删除；无关用户与仅平台能力用户看不到。
    assertEquals(1, forms.deletedForms(50L).size());
    assertEquals(Boolean.TRUE, forms.deletedForms(50L).get(0).get("canRestore"));
    assertEquals(Boolean.FALSE, forms.deletedForms(50L).get(0).get("canPurge"));
    assertEquals(0, forms.deletedForms(30L).size());
    assertEquals(0, forms.deletedForms(60L).size());
    assertThrows(BaseException.class, () -> forms.restoreCollection("A", 30L));
    assertThrows(BaseException.class, () -> forms.restoreCollection("A", 60L));
    assertThrows(BaseException.class, () -> forms.purgeCollection("A", 1L));
    forms.restoreCollection("A", 50L);
    access.requireFill("A", 10L, false);
    assertEquals(0, forms.deletedForms(1L).size());

    assertThrows(BaseException.class, () -> forms.deleteCollection("A", 60L));
    assertThrows(BaseException.class, () -> forms.purgeCollection("A", 60L));
    forms.member("A", 60L, body("canManage", true), 1L);
    forms.deleteCollection("A", 60L);
    assertEquals(1, forms.deletedForms(60L).size());
    forms.restoreCollection("A", 60L);
    assertThrows(BaseException.class, () -> forms.purgeCollection("A", 60L));
    forms.deleteCollection("A", 1L);
    forms.restoreCollection("A", 1L);

    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,user_id) VALUES('D','空表单','测试',0,1)");
    jdbc.update(
        "INSERT INTO rm_demand_form(form_key,visibility,allow_anonymous,published) VALUES('D','LOGIN',FALSE,FALSE)");
    jdbc.update("INSERT INTO fm_user_form_item(form_key,form_item_id) VALUES('D','i1')");
    assertThrows(BaseException.class, () -> forms.purgeCollection("D", 50L));
    Map<String, Object> purged = forms.purgeCollection("D", 1L);
    assertEquals(true, purged.get("purged"));
    assertEquals(0L, store.count("SELECT COUNT(*) FROM fm_user_form WHERE form_key='D'"));
    assertEquals(0L, store.count("SELECT COUNT(*) FROM rm_demand_form WHERE form_key='D'"));
    assertEquals(0L, store.count("SELECT COUNT(*) FROM fm_user_form_item WHERE form_key='D'"));
  }

  @Test
  void recycleBinScopesCollectionsByManagerAndCreator() {
    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,user_id) VALUES('B','设备改善','测试',2,40)");
    jdbc.update(
        "INSERT INTO rm_demand_form(form_key,visibility,allow_anonymous,published) VALUES('B','LOGIN',TRUE,TRUE)");
    jdbc.update(
        "INSERT INTO rm_demand_acl(form_key,user_id,can_fill,can_handle,can_manage) VALUES('B',40,FALSE,FALSE,TRUE)");
    // C 无 ACL 行，仅验证创建人可删除、在回收站可见并恢复。
    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,user_id) VALUES('C','创建单','测试',0,40)");
    jdbc.update(
        "INSERT INTO rm_demand_form(form_key,visibility,allow_anonymous,published) VALUES('C','LOGIN',TRUE,TRUE)");
    forms.deleteCollection("A", 50L);
    forms.deleteCollection("B", 40L);
    forms.deleteCollection("C", 40L);

    assertEquals(3, forms.deletedForms(1L).size());
    assertTrue(
        forms.deletedForms(1L).stream().allMatch(row -> Boolean.TRUE.equals(row.get("canPurge"))));
    List<Map<String, Object>> mine = forms.deletedForms(50L);
    assertEquals(1, mine.size());
    assertEquals("A", mine.get(0).get("formKey"));
    assertEquals(Boolean.FALSE, mine.get(0).get("canPurge"));
    List<Map<String, Object>> owned = forms.deletedForms(40L);
    assertEquals(2, owned.size());
    assertTrue(owned.stream().anyMatch(row -> "B".equals(row.get("formKey"))));
    assertTrue(owned.stream().anyMatch(row -> "C".equals(row.get("formKey"))));
    assertEquals(0, forms.deletedForms(30L).size());
    assertEquals(0, forms.deletedForms(60L).size());

    assertThrows(BaseException.class, () -> forms.restoreCollection("B", 50L));
    assertThrows(BaseException.class, () -> forms.restoreCollection("A", 40L));
    assertThrows(BaseException.class, () -> forms.purgeCollection("A", 50L));
    forms.restoreCollection("B", 40L);
    forms.restoreCollection("C", 40L);
    assertEquals(1, forms.deletedForms(1L).size());
    assertEquals(0L, store.count("SELECT COUNT(*) FROM fm_user_form WHERE form_key='C' AND is_deleted=TRUE"));
    forms.restoreCollection("A", 1L);
    assertEquals(0, forms.deletedForms(1L).size());
  }

  @Test
  void submissionIdentityIsServerControlled() {
    UserFormDataEntity e = new UserFormDataEntity();
    e.setFormKey("A");
    e.setCreateBy("40");
    e.setWxOpenId("private");
    e.setWxUserInfo(Collections.singletonMap("name", "private"));
    e.setDemandAnonymous(true);
    submission.before(e, 10L, false);
    assertNull(e.getCreateBy());
    assertNull(e.getWxOpenId());
    assertNull(e.getWxUserInfo());
    e.setDemandAnonymous(false);
    submission.before(e, 10L, false);
    assertEquals("10", e.getCreateBy());
    e.setId(123L);
    assertThrows(BaseException.class, () -> submission.before(e, 10L, false));
    e.setId(null);
    assertThrows(BaseException.class, () -> submission.before(e, 30L, true));
  }

  @Test
  void requesterCannotReadOthersAndHandlersCannotReplyUnassigned() {
    String id = create(100, 10L, false);
    assertThrows(BaseException.class, () -> workflow.detail(id, 20L, null));
    assertEquals(id, workflow.detail(id, 10L, null).get("id"));
    assertEquals(0L, workflow.list(20L, "mine", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(0L, workflow.list(30L, "table", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertThrows(BaseException.class, () -> workflow.reply(id, "REPLY", "未分派回复", 30L));
    assignTo(id, 30);
    assertThrows(BaseException.class, () -> workflow.reply(id, "REPLY", "越权回复", 40L));
    workflow.reply(id, "REPLY", "正式回复", 30L);
    List<Map<String, Object>> rows =
        (List<Map<String, Object>>)
            workflow.list(30L, "pending", "", "", "", "", "", "", "", 1, 20).get("rows");
    assertNotNull(rows.get(0).get("replyTime"));
    assertEquals(
        0L,
        workflow.list(30L, "pending", "", "", "", "", "", "2000-01-01", "2000-12-31", 1, 20)
            .get("total"));
    assertEquals(
        1L,
        workflow.list(30L, "pending", "", "", "", "", "", "2000-01-01", "2099-12-31", 1, 20)
            .get("total"));
    assertThrows(
        BaseException.class,
        () -> workflow.outcome(id, body("revision", 1, "decision", "REJECTED"), 1L));
  }

  @Test
  void summaryGroupsByFormAndKeepsScopeIsolation() {
    String first = create(100, 10L, false);
    String second = create(101, 10L, false);
    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,user_id) VALUES('B','设备改善','测试',2,1)");
    jdbc.update(
        "INSERT INTO rm_demand_form(form_key,visibility,allow_anonymous,published) VALUES('B','LOGIN',TRUE,TRUE)");
    jdbc.update("UPDATE rm_demand SET form_key='B' WHERE id=?", second);
    assignTo(first, 30);
    List<Map<String, Object>> mine = workflow.summary(10L, "mine");
    assertEquals(2, mine.size());
    Map<String, Object> a = summaryRow(mine, "A");
    Map<String, Object> b = summaryRow(mine, "B");
    assertEquals("需求征集", a.get("formName"));
    assertEquals(1L, ((Number) a.get("total")).longValue());
    assertEquals(1L, ((Number) a.get("unread")).longValue());
    assertEquals(1L, ((Number) a.get("pending")).longValue());
    assertEquals("设备改善", b.get("formName"));
    assertEquals(0L, ((Number) b.get("unread")).longValue());
    assertTrue(workflow.summary(20L, "mine").isEmpty());
    List<Map<String, Object>> pending = workflow.summary(30L, "pending");
    assertEquals(1, pending.size());
    assertEquals("A", pending.get(0).get("formKey"));
    assertThrows(BaseException.class, () -> workflow.summary(10L, "unknown"));
  }

  private Map<String, Object> summaryRow(List<Map<String, Object>> rows, String formKey) {
    return rows.stream()
        .filter(r -> formKey.equals(r.get("formKey")))
        .findFirst()
        .orElseThrow(AssertionError::new);
  }

  @Test
  void fullLifecyclePreservesRepliesAndFiltersPrivateNotes() {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    workflow.reply(id, "DRAFT", "草稿", 30L);
    workflow.reply(id, "NOTE", "内部讨论", 30L);
    Map<String, Object> own = workflow.detail(id, 10L, null);
    assertTrue(((List<?>) own.get("messages")).isEmpty());
    workflow.reply(id, "REPLY", "已收到需求", 30L);
    workflow.reply(id, "REPLY", "正在评估", 30L);
    outcome(id, "ACCEPTED", "PLANNED", "建议采纳", "");
    outcome(id, "ACCEPTED", "IN_PROGRESS", "已安排实施", "");
    assertThrows(BaseException.class, () -> outcome(id, "ACCEPTED", "COMPLETED", "已安排实施", ""));
    outcome(id, "ACCEPTED", "COMPLETED", "已安排实施", "完成部署和验证");
    own = workflow.detail(id, 10L, null);
    assertEquals("COMPLETED", own.get("progress"));
    assertFalse(own.containsKey("queryHash"));
    assertFalse(own.containsKey("dataId"));
    List<Map<String, Object>> messages = (List<Map<String, Object>>) own.get("messages");
    assertEquals(2, messages.stream().filter(m -> "REPLY".equals(m.get("kind"))).count());
    assertFalse(
        messages.stream()
            .anyMatch(m -> Arrays.asList("NOTE", "DRAFT", "AUDIT").contains(m.get("kind"))));
    assertEquals(0L, access.capabilities(30L).get("pending"));
  }

  @Test
  void anonymousCodeIsHashedAndDoesNotAttachToLoggedAccount() {
    String id = create(100, 10L, true);
    Map<String, Object> d = store.one("SELECT * FROM rm_demand WHERE id=?", id);
    assertNull(d.get("submitterId"));
    assertEquals("匿名", d.get("submitterName"));
    assertThrows(BaseException.class, () -> workflow.detail(id, 10L, null));
    assertThrows(BaseException.class, () -> workflow.detail(id, null, "wrong"));
    String code = token();
    jdbc.update("UPDATE rm_demand SET query_hash=? WHERE id=?", hash(code), id);
    assertNotEquals(
        code, store.one("SELECT query_hash FROM rm_demand WHERE id=?", id).get("queryHash"));
    assertEquals(id, workflow.detail(id, null, code).get("id"));
  }

  @Test
  void countersDeduplicateAndReadDoesNotClearNewerUpdate() {
    String id = create(100, 10L, false);
    assertEquals(0L, access.capabilities(10L).get("mineUnread"));
    assignTo(id, 30);
    assertEquals(1L, access.capabilities(30L).get("pending"));
    workflow.reply(id, "REPLY", "回复一", 30L);
    long readVersion =
        number(
            store.one("SELECT public_version FROM rm_demand WHERE id=?", id).get("publicVersion"));
    workflow.reply(id, "REPLY", "回复二", 30L);
    assertEquals(1L, access.capabilities(10L).get("mineUnread"));
    workflow.read("DEMAND", id, readVersion, 10L);
    assertEquals(1L, access.capabilities(10L).get("mineUnread"));
    workflow.read("DEMAND", id, 10000, 10L);
    assertEquals(0L, access.capabilities(10L).get("mineUnread"));
    workflow.reply(id, "NOTE", "备注不通知", 30L);
    assertEquals(0L, access.capabilities(10L).get("mineUnread"));
  }

  @Test
  void publishedFullTicketIsReadableAndHidesInternalMessages() {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    outcome(id, "ACCEPTED", "PLANNED", "准备实施", "");
    workflow.reply(id, "REPLY", "正式回复", 30L);
    workflow.reply(id, "NOTE", "内部备注", 30L);
    workflow.reply(id, "DRAFT", "内部草稿", 30L);
    Map<String, Object> p = body("published", true, "version", 0);
    assertThrows(BaseException.class, () -> workflow.publish(id, p, 30L));
    workflow.publish(id, p, 1L);
    Map<String, Object> publicRow = workflow.publications(20L, false).get(0);
    assertEquals("A", publicRow.get("formKey"));
    assertEquals("需求征集", publicRow.get("formName"));
    assertEquals("人员10", publicRow.get("submitterName"));
    assertEquals("人员30", publicRow.get("handlerName"));
    assertEquals("FULL", publicRow.get("mode"));
    assertEquals(id, publicRow.get("demandId"));
    assertEquals("改进建议100", publicRow.get("title"));
    assertNotNull(publicRow.get("createTime"));
    String publicationId = publicRow.get("id").toString();
    assertEquals(1L, access.capabilities(20L).get("publicationUnread"));
    outcome(id, "ACCEPTED", "COMPLETED", "实施完成", "私有完成记录");
    // 完整工单实时展示，不冻结发布时的快照。
    Map<String, Object> published = workflow.publication(publicationId, 20L);
    assertEquals("FULL", published.get("mode"));
    assertEquals(id, published.get("demandId"));
    assertEquals("需求征集", published.get("formName"));
    assertFalse(published.containsKey("formKey"));
    assertFalse(published.containsKey("content"));
    Map<String, Object> detail = workflow.detail(id, 20L, null);
    assertTrue(detail.containsKey("originalData"));
    assertFalse(flag(detail.get("canViewTable")));
    assertTrue(detail.containsKey("approvalSteps"));
    List<String> kinds = new ArrayList<>();
    for (Object item : (List<?>) detail.get("messages"))
      kinds.add(String.valueOf(((Map<?, ?>) item).get("kind")));
    assertTrue(kinds.contains("REPLY"));
    assertFalse(kinds.contains("NOTE"));
    assertFalse(kinds.contains("DRAFT"));
    assertFalse(kinds.contains("AUDIT"));
    workflow.read("PUBLICATION", publicationId, 1, 20L);
    assertEquals(0L, access.capabilities(20L).get("publicationUnread"));
    workflow.publish(id, body("published", false, "version", 1), 1L);
    assertTrue(workflow.publications(20L, false).isEmpty());
    assertThrows(BaseException.class, () -> workflow.publication(publicationId, 20L));
    assertThrows(BaseException.class, () -> workflow.detail(id, 20L, null));
  }

  @Test
  void briefPublicationKeepsSnapshotAndDoesNotOpenTicket() {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    outcome(id, "ACCEPTED", "PLANNED", "准备实施", "");
    workflow.publish(
        id,
        body(
            "published", true, "version", 0, "mode", "BRIEF",
            "title", "简要标题", "summary", "简要摘要", "content", "简要正文"),
        1L);
    assertEquals(
        "BRIEF",
        store.one("SELECT mode FROM rm_demand_publication WHERE demand_id=?", id).get("mode"));
    Map<String, Object> row = workflow.publications(20L, false).get(0);
    assertEquals("BRIEF", row.get("mode"));
    assertEquals("简要标题", row.get("title"));
    Map<String, Object> published = workflow.publication(row.get("id").toString(), 20L);
    assertEquals("BRIEF", published.get("mode"));
    assertEquals("简要摘要", published.get("summary"));
    assertEquals("简要正文", published.get("content"));
    // 简要公示不公开完整工单。
    assertThrows(BaseException.class, () -> workflow.detail(id, 20L, null));
    String blank = create(101, 10L, false);
    assertThrows(
        BaseException.class,
        () ->
            workflow.publish(
                blank,
                body("published", true, "version", 0, "mode", "BRIEF", "title", "", "content", ""),
                1L));
  }

  @Test
  void publicationBriefFeedsWholeTicketAndSkipsInternalNotes() {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    outcome(id, "ACCEPTED", "PLANNED", "采纳说明", "");
    workflow.reply(id, "REPLY", "正式回复内容", 30L);
    workflow.reply(id, "NOTE", "内部备注不应出现", 30L);
    workflow.reply(id, "DRAFT", "草稿不应出现", 30L);
    when(fields.listFormFields("A"))
        .thenReturn(
            Arrays.asList(
                new FormFieldVO("title", "需求标题", "INPUT"),
                new FormFieldVO("content", "需求内容", "TEXTAREA")));
    String input = brief.input(id, 50L);
    assertTrue(input.contains("改进建议100"));
    assertTrue(input.contains("需求标题"));
    assertTrue(input.contains("正式回复内容"));
    assertTrue(input.contains("采纳说明"));
    assertTrue(input.contains("经办人"));
    assertFalse(input.contains("内部备注不应出现"));
    assertFalse(input.contains("草稿不应出现"));
    assertFalse(input.contains("storage.test"));
    assertThrows(BaseException.class, () -> brief.input(id, 30L));
  }

  @Test
  void publicationArchiveDeleteAndDeletedFormFiltering() {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    outcome(id, "ACCEPTED", "PLANNED", "准备实施", "");
    workflow.reply(id, "REPLY", "正式回复", 30L);
    workflow.publish(
        id,
        body("published", true, "version", 0, "title", "标题", "summary", "摘要", "content", "正文"),
        1L);
    Map<String, Object> row = workflow.publications(50L, false).get(0);
    String publicationId = row.get("id").toString();
    long version = number(row.get("version"));
    assertEquals(Boolean.FALSE, row.get("archived"));
    assertThrows(
        BaseException.class,
        () ->
            workflow.archivePublication(
                publicationId, body("archived", true, "version", version), 20L));

    workflow.archivePublication(publicationId, body("archived", true, "version", version), 50L);
    assertTrue(workflow.publications(20L, false).isEmpty());
    assertEquals(1, workflow.publications(50L, true).size());
    assertEquals(Boolean.TRUE, workflow.publications(50L, true).get(0).get("archived"));
    assertEquals(0L, access.capabilities(20L).get("publicationUnread"));
    // 归档只影响公示可见性，未办结需求仍在待办。
    assertEquals(1L, workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));

    long archivedVersion = number(workflow.publications(50L, true).get(0).get("version"));
    workflow.archivePublication(
        publicationId, body("archived", false, "version", archivedVersion), 50L);
    assertEquals(1, workflow.publications(20L, false).size());
    assertEquals(1L, workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));

    long restoredVersion = number(workflow.publications(20L, false).get(0).get("version"));
    // 单据管理员可删除本单公示；普通读者与经办人不能删除。
    assertThrows(
        BaseException.class,
        () -> workflow.deletePublication(publicationId, body("version", restoredVersion), 20L));
    assertThrows(
        BaseException.class,
        () -> workflow.deletePublication(publicationId, body("version", restoredVersion), 30L));
    workflow.deletePublication(publicationId, body("version", restoredVersion), 50L);
    assertTrue(workflow.publications(20L, false).isEmpty());
    assertTrue(workflow.publications(50L, true).isEmpty());
    assertThrows(BaseException.class, () -> workflow.publication(publicationId, 20L));
    assertEquals(1L, workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));

    workflow.skipPublication(
        id,
        number(store.one("SELECT revision FROM rm_demand WHERE id=?", id).get("revision")),
        1L);
    assertEquals(0L, workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));

    String second = create(101, 10L, false);
    assignTo(second, 30);
    outcome(second, "DEFERRED", "NONE", "暂缓说明", "");
    workflow.reply(second, "REPLY", "正式回复", 1L);
    workflow.publish(
        second,
        body("published", true, "version", 0, "title", "标题二", "summary", "摘要二", "content", "正文二"),
        1L);
    Map<String, Object> secondRow = workflow.publications(20L, false).get(0);
    assertEquals("A", secondRow.get("formKey"));
    forms.deleteCollection("A", 1L);
    assertTrue(workflow.publications(20L, false).isEmpty());
    assertEquals(0L, access.capabilities(20L).get("publicationUnread"));
    assertThrows(
        BaseException.class,
        () -> workflow.publication(secondRow.get("id").toString(), 20L));
  }

  @Test
  void selectedFormPublicationRespectsAudience() {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    outcome(id, "DEFERRED", "NONE", "暂缓说明", "");
    workflow.reply(id, "REPLY", "正式回复", 1L);
    workflow.publish(
        id,
        body("published", true, "version", 0, "title", "标题", "summary", "摘要", "content", "正文"),
        1L);
    jdbc.update(
        "UPDATE rm_demand_form SET visibility='SELECTED',allow_anonymous=FALSE WHERE form_key='A'");
    assertTrue(workflow.publications(20L, false).isEmpty());
    assertEquals(0L, access.capabilities(20L).get("publicationUnread"));
    forms.member("A", 20L, body("canFill", true, "canHandle", false), 1L);
    assertEquals(1, workflow.publications(20L, false).size());
  }

  @Test
  void staleConcurrentOutcomeDoesNotOverwriteWinner() throws Exception {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    long revision =
        number(store.one("SELECT revision FROM rm_demand WHERE id=?", id).get("revision"));
    ExecutorService executor = Executors.newFixedThreadPool(2);
    CountDownLatch start = new CountDownLatch(1);
    Callable<Boolean> task =
        () -> {
          start.await();
          try {
            tx.execute(
                status -> {
                  workflow.outcome(
                      id,
                      body(
                          "revision",
                          revision,
                          "decision",
                          "ACCEPTED",
                          "progress",
                          "PLANNED",
                          "reason",
                          "采纳",
                          "completion",
                          ""),
                      30L);
                  return null;
                });
            return true;
          } catch (BaseException e) {
            return false;
          }
        };
    Future<Boolean> a = executor.submit(task), b = executor.submit(task);
    start.countDown();
    assertNotEquals(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
    executor.shutdownNow();
    assertEquals(
        revision + 1,
        number(store.one("SELECT revision FROM rm_demand WHERE id=?", id).get("revision")));
  }

  @Test
  void legacyCreateGuardAndModuleOffCompatibility() throws Exception {
    DemandGuard guard = new DemandGuard(access);
    MockHttpServletRequest r = new MockHttpServletRequest();
    r.setServletPath("/user/form/create");
    r.setAttribute("userId", 30L);
    HandlerMethod method =
        new HandlerMethod(
            mock(UserFormController.class),
            UserFormController.class.getMethod(
                "createForm", com.tduck.cloud.form.entity.UserFormEntity.class, Long.class));
    assertThrows(
        BaseException.class, () -> guard.preHandle(r, new MockHttpServletResponse(), method));
    grant(60, DemandPermissions.FORM_MANAGE);
    r.setAttribute("userId", 60L);
    assertTrue(guard.preHandle(r, new MockHttpServletResponse(), method));
    r.setServletPath("/user/form/item/create");
    assertTrue(guard.preHandle(r, new MockHttpServletResponse(), method));
    r.setServletPath("/user/form/wx/notify-qrcode");
    assertTrue(guard.preHandle(r, new MockHttpServletResponse(), method));
    r.setServletPath("/user/form/data/list");
    assertThrows(
        BaseException.class, () -> guard.preHandle(r, new MockHttpServletResponse(), method));
    properties.setEnabled(false);
    assertTrue(guard.preHandle(r, new MockHttpServletResponse(), method));
    UserFormDataEntity e = new UserFormDataEntity();
    e.setFormKey("ordinary");
    submission.before(e, null, false);
    Map<String, Object> result = new HashMap<>();
    submission.after(e, result, null, false);
    assertTrue(result.isEmpty());
  }

  @Test
  void attachmentRequiresExactMembershipAndStaticPathIsDenied() throws Exception {
    String id = create(100, 10L, false);
    String url = "http://storage.test/u/A/file.pdf";
    assertEquals(url, workflow.attachment(id, url, 10L, null));
    assertThrows(BaseException.class, () -> workflow.attachment(id, url + "/other", 10L, null));
    assertThrows(BaseException.class, () -> workflow.attachment(id, url, 20L, null));
    DemandFileGuard guard = new DemandFileGuard(access, store);
    MockHttpServletRequest r = new MockHttpServletRequest();
    r.setServletPath(
        "/u/"
            + org.springframework.util.DigestUtils.md5DigestAsHex("A".getBytes("UTF-8"))
            + "/file.pdf");
    MockHttpServletResponse response = new MockHttpServletResponse();
    MockFilterChain chain = new MockFilterChain();
    guard.doFilter(r, response, chain);
    assertEquals(403, response.getStatus());
    assertNull(chain.getRequest());
    MockHttpServletRequest repeated = new MockHttpServletRequest();
    repeated.setServletPath(r.getServletPath().replace("/u/", "/u//"));
    MockHttpServletResponse denied = new MockHttpServletResponse();
    guard.doFilter(repeated, denied, new MockFilterChain());
    assertEquals(403, denied.getStatus());
  }

  @Test
  void rejectedEndsAndDeferredRemainsInPending() {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    outcome(id, "DEFERRED", "NONE", "待条件成熟", "");
    assertEquals(1L, access.capabilities(30L).get("pending"));
    outcome(id, "REJECTED", "NONE", "超出需求范围", "");
    assertEquals(0L, access.capabilities(30L).get("pending"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void collectOnlyUnreadPendingClearsPerReader() {
    jdbc.update("UPDATE rm_demand_form SET collect_only=TRUE WHERE form_key='A'");
    String id = create(100, 10L, false);
    forms.member("A", 20L, body("canManage", true), 1L);
    long version =
        number(
            store.one("SELECT public_version FROM rm_demand WHERE id=?", id).get("publicVersion"));
    assertEquals(1L, access.capabilities(50L).get("pending"));
    assertEquals(1L, access.capabilities(20L).get("pending"));
    assertEquals(1L, access.capabilities(1L).get("pending"));
    assertEquals(
        1L, workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
    List<Map<String, Object>> pendingRows =
        (List<Map<String, Object>>)
            workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("rows");
    assertEquals(Boolean.TRUE, pendingRows.get(0).get("unread"));
    assertEquals(1, workflow.summary(50L, "pending").size());
    assertEquals(1L, number(workflow.summary(50L, "pending").get(0).get("unread")));

    workflow.read("DEMAND", id, version, 50L);
    assertEquals(0L, access.capabilities(50L).get("pending"));
    assertEquals(
        0L, workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(0, workflow.summary(50L, "pending").size());
    assertEquals(1L, access.capabilities(20L).get("pending"));
    assertEquals(1L, access.capabilities(1L).get("pending"));

    workflow.read("DEMAND", id, version, 20L);
    workflow.read("DEMAND", id, version, 1L);
    assertEquals(0L, access.capabilities(20L).get("pending"));
    assertEquals(0L, access.capabilities(1L).get("pending"));
  }

  @Test
  void collectOnlyRejectsHandlingAndKeepsReadDelete() {
    jdbc.update("UPDATE rm_demand_form SET collect_only=TRUE WHERE form_key='A'");
    String id = create(100, 10L, false);
    assertThrows(BaseException.class, () -> workflow.assign(id, 30L, revision(id), 1L));
    assertThrows(
        BaseException.class,
        () ->
            workflow.outcome(
                id,
                body(
                    "revision",
                    revision(id),
                    "decision",
                    "ACCEPTED",
                    "progress",
                    "PLANNED",
                    "reason",
                    "采纳说明",
                    "completion",
                    ""),
                1L));
    assertThrows(BaseException.class, () -> workflow.reply(id, "REPLY", "回复", 1L));
    assertThrows(BaseException.class, () -> workflow.followUp(id, "追问", 10L));
    assertThrows(
        BaseException.class,
        () -> workflow.publish(id, body("published", true, "version", 0), 1L));
    assertThrows(BaseException.class, () -> workflow.autoPublish(id, revision(id), 1L));
    assertThrows(BaseException.class, () -> workflow.skipPublication(id, revision(id), 1L));
    long version =
        number(
            store.one("SELECT public_version FROM rm_demand WHERE id=?", id).get("publicVersion"));
    workflow.read("DEMAND", id, version, 1L);
    workflow.deleteDemand(id, revision(id), 1L);
    assertEquals(1L, store.count("SELECT COUNT(*) FROM rm_demand WHERE id=?", id));
    assertNotNull(store.one("SELECT deleted_at FROM rm_demand WHERE id=?", id).get("deletedAt"));
    assertTrue(workflow.deletedDemands(1L).stream().anyMatch(row -> id.equals(String.valueOf(row.get("id")))));
  }

  @Test
  void collectOnlyDetailHidesHandling() {
    jdbc.update("UPDATE rm_demand_form SET collect_only=TRUE WHERE form_key='A'");
    String id = create(100, 10L, false);
    Map<String, Object> manager = workflow.detail(id, 50L, null);
    assertEquals(Boolean.TRUE, manager.get("collectOnly"));
    assertEquals(Boolean.FALSE, manager.get("canHandle"));
    assertEquals(Boolean.FALSE, manager.get("canAssign"));
    assertEquals(Boolean.FALSE, manager.get("canPublish"));
    assertEquals(Boolean.FALSE, manager.get("canFollowUp"));
    assertEquals(Boolean.FALSE, manager.get("followupPending"));
    assertNull(manager.get("publication"));
    Map<String, Object> submitter = workflow.detail(id, 10L, null);
    assertEquals(Boolean.FALSE, submitter.get("canFollowUp"));
    assertEquals(Boolean.FALSE, submitter.get("canHandle"));
  }

  @Test
  void collectOnlyConfigureAndListAreConsistent() {
    forms.configure(
        "A",
        body(
            "visibility",
            "LOGIN",
            "allowAnonymous",
            true,
            "published",
            true,
            "collectOnly",
            true,
            "revision",
            0),
        1L);
    Map<String, Object> adminRow = forms.list(1L, true).get(0);
    assertEquals(Boolean.TRUE, adminRow.get("collectOnly"));
    assertEquals(Boolean.TRUE, forms.info("A", 10L).get("collectOnly"));
    Map<String, Object> employeeRow = forms.list(10L, false).get(0);
    assertEquals(Boolean.TRUE, employeeRow.get("collectOnly"));
    assertEquals(Boolean.TRUE, employeeRow.get("canFill"));
    forms.configure(
        "A",
        body(
            "visibility",
            "LOGIN",
            "allowAnonymous",
            true,
            "published",
            true,
            "collectOnly",
            false,
            "revision",
            1),
        1L);
    assertEquals(Boolean.FALSE, forms.list(1L, true).get(0).get("collectOnly"));
  }

  @Test
  void selectedFormVisibleToFillHandleManageButNotOthers() {
    jdbc.update("UPDATE rm_demand_form SET visibility='SELECTED' WHERE form_key='A'");
    forms.member("A", 40L, body("canFill", true, "canHandle", false), 1L);
    assertEquals(1, forms.list(40L, false).size());
    assertEquals(1, forms.list(30L, false).size());
    assertEquals(1, forms.list(50L, false).size());
    assertTrue(forms.list(60L, false).isEmpty());
    assertTrue(forms.list(10L, false).isEmpty());
    Map<String, Object> fill = forms.list(40L, false).get(0);
    assertEquals(Boolean.TRUE, fill.get("canFill"));
    Map<String, Object> handle = forms.list(30L, false).get(0);
    assertEquals(Boolean.FALSE, handle.get("canFill"));
    assertEquals(Boolean.TRUE, handle.get("canHandle"));
    Map<String, Object> manage = forms.list(50L, false).get(0);
    assertEquals(Boolean.FALSE, manage.get("canFill"));
    assertEquals(Boolean.TRUE, manage.get("canManage"));
    assertThrows(BaseException.class, () -> access.requireFill("A", 30L, false));
    assertThrows(BaseException.class, () -> access.requireFill("A", 50L, false));
    access.requireFill("A", 40L, false);
  }

  @Test
  void globalAdminPendingIncludesCollectOnlyUntilRead() {
    String id = create(100, 10L, false);
    assertEquals(1L, access.capabilities(1L).get("pending"));
    jdbc.update("UPDATE rm_demand_form SET collect_only=TRUE WHERE form_key='A'");
    assertEquals(1L, access.capabilities(1L).get("pending"));
    long version =
        number(
            store.one("SELECT public_version FROM rm_demand WHERE id=?", id).get("publicVersion"));
    workflow.read("DEMAND", id, version, 1L);
    assertEquals(0L, access.capabilities(1L).get("pending"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void followupVisibleToSubmitterAndStaffButNotOtherUsers() {
    String id = create(100, 10L, false);
    long publicVersion =
        number(
            store.one("SELECT public_version FROM rm_demand WHERE id=?", id).get("publicVersion"));
    workflow.followUp(id, "补充说明", 10L);
    Map<String, Object> message =
        store.one(
            "SELECT author_id,author_name,kind,content FROM rm_demand_message WHERE demand_id=? AND kind='FOLLOWUP'",
            id);
    assertNotNull(message);
    assertEquals("10", message.get("authorId"));
    assertEquals("人员10", message.get("authorName"));
    assertEquals("补充说明", message.get("content"));
    // 追问不增加填报者未读。
    assertEquals(publicVersion, number(
        store.one("SELECT public_version FROM rm_demand WHERE id=?", id).get("publicVersion")));
    assertEquals(0L, access.capabilities(10L).get("mineUnread"));

    Map<String, Object> own = workflow.detail(id, 10L, null);
    assertEquals(Boolean.TRUE, own.get("canFollowUp"));
    assertEquals(Boolean.TRUE, own.get("followupPending"));
    assertTrue(
        ((List<Map<String, Object>>) own.get("messages"))
            .stream().anyMatch(m -> "FOLLOWUP".equals(m.get("kind"))));
    Map<String, Object> handler = workflow.detail(id, 30L, null);
    assertEquals(Boolean.FALSE, handler.get("canFollowUp"));
    assertEquals(Boolean.TRUE, handler.get("followupPending"));
    assertTrue(
        ((List<Map<String, Object>>) handler.get("messages"))
            .stream().anyMatch(m -> "FOLLOWUP".equals(m.get("kind"))));
    assertThrows(BaseException.class, () -> workflow.detail(id, 20L, null));

    List<Map<String, Object>> rows =
        (List<Map<String, Object>>)
            workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("rows");
    assertEquals(Boolean.TRUE, rows.get(0).get("followupPending"));
    assertFalse(rows.get(0).containsKey("followupAt"));
  }

  @Test
  void followupAfterRejectedOrCompletedReturnsToPending() {
    String rejected = create(100, 10L, false);
    assignTo(rejected, 30);
    outcome(rejected, "REJECTED", "NONE", "超出范围", "");
    assertEquals(0L, access.capabilities(30L).get("pending"));
    assertEquals(0L, access.capabilities(50L).get("pending"));
    long publicVersion =
        number(
            store.one("SELECT public_version FROM rm_demand WHERE id=?", rejected)
                .get("publicVersion"));
    workflow.followUp(rejected, "为什么不采纳", 10L);
    assertEquals(
        publicVersion,
        number(
            store.one("SELECT public_version FROM rm_demand WHERE id=?", rejected)
                .get("publicVersion")));
    assertEquals(1L, access.capabilities(30L).get("pending"));
    assertEquals(1L, access.capabilities(50L).get("pending"));
    assertEquals(
        1L, workflow.list(30L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(
        1L, workflow.list(50L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(Boolean.TRUE, workflow.detail(rejected, 30L, null).get("followupPending"));

    String completed = create(101, 10L, false);
    assignTo(completed, 30);
    outcome(completed, "ACCEPTED", "COMPLETED", "采纳", "完成实施");
    // 已完成本身不进入待办，但上一条追问需求仍在待办中。
    assertEquals(1L, access.capabilities(30L).get("pending"));
    workflow.followUp(completed, "验收仍有问题", 10L);
    assertEquals(2L, access.capabilities(30L).get("pending"));
    assertEquals(2L, access.capabilities(50L).get("pending"));
    assertEquals(
        2L, workflow.list(30L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
    List<Map<String, Object>> summary = workflow.summary(50L, "pending");
    assertEquals(1, summary.size());
    assertEquals(2L, ((Number) summary.get(0).get("pending")).longValue());
  }

  @Test
  void formalReplyClearsFollowupAndNotifiesSubmitter() {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    outcome(id, "REJECTED", "NONE", "超出范围", "");
    long beforeVersion =
        number(
            store.one("SELECT public_version FROM rm_demand WHERE id=?", id).get("publicVersion"));
    workflow.read("DEMAND", id, beforeVersion, 10L);
    assertEquals(0L, access.capabilities(10L).get("mineUnread"));
    workflow.followUp(id, "追问内容", 10L);
    assertEquals(1L, access.capabilities(30L).get("pending"));
    // 追问本身不增加填报者未读。
    assertEquals(0L, access.capabilities(10L).get("mineUnread"));

    workflow.reply(id, "REPLY", "已答复追问", 30L);
    assertNull(store.one("SELECT followup_at FROM rm_demand WHERE id=?", id).get("followupAt"));
    assertEquals(Boolean.FALSE, workflow.detail(id, 10L, null).get("followupPending"));
    assertEquals(0L, access.capabilities(30L).get("pending"));
    assertEquals(0L, access.capabilities(50L).get("pending"));
    assertEquals(1L, access.capabilities(10L).get("mineUnread"));
    long version =
        number(
            store.one("SELECT public_version FROM rm_demand WHERE id=?", id).get("publicVersion"));
    workflow.read("DEMAND", id, version, 10L);
    assertEquals(0L, access.capabilities(10L).get("mineUnread"));

    // 正式回复之后的新追问重新进入待办。
    workflow.followUp(id, "还有疑问", 10L);
    assertEquals(1L, access.capabilities(30L).get("pending"));
    assertEquals(Boolean.TRUE, workflow.detail(id, 30L, null).get("followupPending"));
  }

  @Test
  void noteEventAndDraftDoNotClearFollowup() {
    String id = create(100, 10L, false);
    assignTo(id, 30);
    workflow.followUp(id, "追问内容", 10L);
    workflow.reply(id, "NOTE", "内部备注", 30L);
    assertNotNull(store.one("SELECT followup_at FROM rm_demand WHERE id=?", id).get("followupAt"));
    assertEquals(Boolean.TRUE, workflow.detail(id, 30L, null).get("followupPending"));
    workflow.reply(id, "DRAFT", "内部草稿", 30L);
    assertNotNull(store.one("SELECT followup_at FROM rm_demand WHERE id=?", id).get("followupAt"));
    outcome(id, "ACCEPTED", "IN_PROGRESS", "已安排实施", "");
    assertNotNull(store.one("SELECT followup_at FROM rm_demand WHERE id=?", id).get("followupAt"));
    assertEquals(1L, workflow.list(30L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_message WHERE demand_id=? AND kind='FOLLOWUP'", id));
  }

  @Test
  void followupRejectsNonOwnerAnonymousDeletedFormAndInvalidContent() {
    String id = create(100, 10L, false);
    BaseException nonOwner =
        assertThrows(BaseException.class, () -> workflow.followUp(id, "越权追问", 20L));
    assertEquals(403, nonOwner.getCode());
    assertEquals(
        0L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_message WHERE demand_id=? AND kind='FOLLOWUP'", id));
    assertThrows(BaseException.class, () -> workflow.followUp(id, "   ", 10L));
    assertThrows(
        BaseException.class,
        () -> workflow.followUp(id, String.join("", Collections.nCopies(10001, "长")), 10L));
    assertNull(store.one("SELECT followup_at FROM rm_demand WHERE id=?", id).get("followupAt"));

    String anonymous = create(101, 10L, true);
    assertThrows(BaseException.class, () -> workflow.followUp(anonymous, "匿名追问", 10L));
    assertThrows(BaseException.class, () -> workflow.followUp(anonymous, "匿名追问", null));
    assertNull(
        store.one("SELECT followup_at FROM rm_demand WHERE id=?", anonymous).get("followupAt"));

    String removed = create(102, 10L, false);
    jdbc.update("UPDATE fm_user_form SET is_deleted=TRUE WHERE form_key='A'");
    BaseException deleted =
        assertThrows(BaseException.class, () -> workflow.followUp(removed, "已删除", 10L));
    assertEquals(403, deleted.getCode());
    assertThrows(BaseException.class, () -> workflow.followUp("missing", "内容", 10L));
  }

  @Test
  void userManageEndpointsRequireCapabilityAndIgnorePasswordOnUpdate() throws Exception {
    grant(30, DemandPermissions.USER_MANAGE);
    when(users.page(any(), any())).thenReturn(null);
    when(users.updateById(any())).thenReturn(true);
    com.tduck.cloud.account.util.JwtUtils jwt = mock(com.tduck.cloud.account.util.JwtUtils.class);
    when(jwt.getHeader()).thenReturn("token");
    when(jwt.getClaimByToken(anyString()))
        .thenAnswer(
            i -> {
              String token = i.getArgument(0);
              if (!token.matches("qa[0-9]+")) return null;
              io.jsonwebtoken.Claims claims = mock(io.jsonwebtoken.Claims.class);
              when(claims.getSubject()).thenReturn(token.substring(2));
              when(claims.getExpiration()).thenReturn(new Date(System.currentTimeMillis() + 60000));
              return claims;
            });
    com.tduck.cloud.account.service.UserTokenService sessions =
        mock(com.tduck.cloud.account.service.UserTokenService.class);
    when(sessions.verifyToken(anyString(), anyLong())).thenReturn(true);
    org.springframework.test.web.servlet.MockMvc mvc =
        org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
                new com.tduck.cloud.api.web.controller.UserManageController(users, access))
            .setControllerAdvice(new com.tduck.cloud.api.exception.BaseExceptionHandler())
            .addInterceptors(new com.tduck.cloud.api.web.interceptor.AuthorizationInterceptor(jwt, sessions))
            .build();
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                "/mange/user/page"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(401));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/mange/user/page")
                .header("token", "qa20"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/mange/user/page")
                .header("token", "qa30"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/mange/user/update")
                .header("token", "qa30")
                .contentType("application/json")
                .content("{\"id\":30,\"name\":\"新名字\",\"password\":\"should-not-change\"}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    org.mockito.ArgumentCaptor<UserEntity> captor =
        org.mockito.ArgumentCaptor.forClass(UserEntity.class);
    verify(users).updateById(captor.capture());
    assertNull(captor.getValue().getPassword());
    assertNull(captor.getValue().getPasswordType());
    assertNull(captor.getValue().getNeedChangePassword());
  }

  @Test
  void httpEndpointsApplyRealAuthorizationInterceptor() throws Exception {
    String id = create(100, 10L, false);
    grant(60, DemandPermissions.FORM_MANAGE);
    assignTo(id, 30);
    String deletedId = create(101, 10L, false);
    assignTo(deletedId, 30);
    com.tduck.cloud.account.util.JwtUtils jwt = mock(com.tduck.cloud.account.util.JwtUtils.class);
    when(jwt.getHeader()).thenReturn("token");
    when(jwt.getClaimByToken(anyString()))
        .thenAnswer(
            i -> {
              String token = i.getArgument(0);
              if (!token.matches("qa[0-9]+")) return null;
              io.jsonwebtoken.Claims claims = mock(io.jsonwebtoken.Claims.class);
              when(claims.getSubject()).thenReturn(token.substring(2));
              when(claims.getExpiration()).thenReturn(new Date(System.currentTimeMillis() + 60000));
              return claims;
            });
    com.tduck.cloud.account.service.UserTokenService sessions =
        mock(com.tduck.cloud.account.service.UserTokenService.class);
    when(sessions.verifyToken(anyString(), anyLong())).thenReturn(true);
    org.springframework.test.web.servlet.MockMvc mvc =
        org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
                new DemandController(
                    access,
                    forms,
                    workflow,
                    export,
                    departments,
                    notices,
                    required,
                    approval,
                    brief,
                    store))
            .setControllerAdvice(new com.tduck.cloud.api.exception.BaseExceptionHandler())
            .addInterceptors(
                new com.tduck.cloud.api.web.interceptor.AuthorizationInterceptor(jwt, sessions),
                new DemandGuard(access),
                new DemandRateLimit())
            .build();
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                "/demand-api/requests/" + id))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(401));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/requests/" + id)
                .header("token", "qa20"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/requests/" + id)
                .header("token", "qa10"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data.canHandle")
                .value(false));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/requests/" + id + "/messages")
                .header("token", "qa40")
                .contentType("application/json")
                .content("{\"kind\":\"REPLY\",\"content\":\"越权\"}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/requests/" + id + "/messages")
                .header("token", "qa30")
                .contentType("application/json")
                .content("{\"kind\":\"REPLY\",\"content\":\"授权回复\"}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/admin/forms")
                .header("token", "qa30"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/admin/forms")
                .header("token", "qa60"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data")
                .isEmpty());
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/admin/forms/sort")
                .header("token", "qa60")
                .contentType("application/json")
                .content("{\"formKeys\":[\"A\"]}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    grant(60, DemandPermissions.FORM_SORT);
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/admin/forms/sort")
                .header("token", "qa60")
                .contentType("application/json")
                .content("{\"formKeys\":[\"A\"]}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/admin/forms/sort")
                .header("token", "qa1")
                .contentType("application/json")
                .content("{\"formKeys\":[\"A\"]}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/admin/roles")
                .header("token", "qa60"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/admin/permissions")
                .header("token", "qa60"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/admin/permissions")
                .header("token", "qa1"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data.capabilities.length()")
                .value(3));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/admin/permissions/30")
                .header("token", "qa1")
                .contentType("application/json")
                .content("{\"capabilities\":[\"org\"]}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    assertTrue(access.capability(30L, DemandPermissions.ORG));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/admin/forms")
                .header("token", "qa30"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/requests")
                .param("scope", "managed")
                .header("token", "qa60"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data.total")
                .value(0));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/forms/A/handlers")
                .header("token", "qa50"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/forms/A/handlers")
                .header("token", "qa30"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/export/requests")
                .param("scope", "table")
                .header("token", "qa30"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                .string(
                    "Content-Type",
                    org.hamcrest.Matchers.containsString("spreadsheetml")));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/requests/" + id + "/publication/skip")
                .header("token", "qa30")
                .contentType("application/json")
                .content("{\"revision\":" + revision(id) + "}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/requests/" + id + "/publication/skip")
                .header("token", "qa50")
                .contentType("application/json")
                .content("{\"revision\":" + revision(id) + "}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
                    "/demand-api/admin/forms/A/members/30")
                .header("token", "qa30"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
                    "/demand-api/admin/forms/A/members/30")
                .header("token", "qa1"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/requests/" + deletedId + "/delete")
                .header("token", "qa30")
                .contentType("application/json")
                .content("{\"revision\":" + revision(deletedId) + "}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/requests/" + deletedId + "/delete")
                .header("token", "qa50")
                .contentType("application/json")
                .content("{\"revision\":" + revision(deletedId) + "}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    assertNotNull(store.one("SELECT deleted_at FROM rm_demand WHERE id=?", deletedId).get("deletedAt"));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/requests/deleted")
                .header("token", "qa50"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.length()")
                .value(1))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data[0].id")
                .value(deletedId))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data[0].canPurge")
                .value(false));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/requests/deleted")
                .header("token", "qa30"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.length()")
                .value(0));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/requests/deleted")
                .header("token", "qa1"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data[0].canPurge")
                .value(true));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/requests/deleted/summary")
                .header("token", "qa50"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.length()")
                .value(1))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data[0].formKey")
                .value("A"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data[0].deletedCount")
                .value(1));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/requests/deleted/summary")
                .header("token", "qa30"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.length()")
                .value(0));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/requests/deleted/page")
                .param("formKey", "A")
                .header("token", "qa50"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data.total")
                .value(1))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data.rows[0].id")
                .value(deletedId))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data.rows[0].handlerName")
                .value("人员30"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data.rows[0].canPurge")
                .value(false));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/requests/deleted/page")
                .param("formKey", "A")
                .header("token", "qa30"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/requests/deleted/page")
                .param("formKey", "A")
                .header("token", "qa1"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data.rows[0].canPurge")
                .value(true));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/requests/deleted/page")
                .header("token", "qa1"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(400));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/requests/" + deletedId)
                .header("token", "qa10"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/requests/" + deletedId + "/purge")
                .header("token", "qa50"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/requests/" + deletedId + "/restore")
                .header("token", "qa30"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/requests/" + deletedId + "/restore")
                .header("token", "qa50"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    assertNull(store.one("SELECT deleted_at FROM rm_demand WHERE id=?", deletedId).get("deletedAt"));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/requests/deleted")
                .header("token", "qa1"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.length()")
                .value(0));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/requests/" + deletedId + "/delete")
                .header("token", "qa50")
                .contentType("application/json")
                .content("{\"revision\":" + revision(deletedId) + "}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/requests/" + deletedId + "/purge")
                .header("token", "qa1"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/admin/forms/deleted")
                .header("token", "qa50"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                "/demand-api/notices"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(401));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/demand-api/notices")
                .header("token", "qa20"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
    assertTrue(store.one("SELECT id FROM rm_demand WHERE id=?", deletedId) == null);
    assertFalse(
        forms.members("A", 1L).stream().anyMatch(row -> number(row.get("userId")) == 30L));
    saveRequired("USER", 20);
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/admin/forms/A/required-members/remind")
                .header("token", "qa10")
                .contentType("application/json")
                .content("{}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(403));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/admin/forms/A/required-members/remind")
                .header("token", "qa50")
                .contentType("application/json")
                .content("{}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data.sent")
                .value(1));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/admin/forms/A/required-members/remind")
                .header("token", "qa50")
                .contentType("application/json")
                .content("{}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data.sent")
                .value(0))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.data.skipped")
                .value(1));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/demand-api/admin/forms/A/required-members/remind")
                .header("token", "qa1")
                .contentType("application/json")
                .content("{}"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                .value(200));
  }

  private Timestamp in(long millis) {
    return new Timestamp(System.currentTimeMillis() + millis);
  }

  private void configureRound(
      String mode, String period, Timestamp end, boolean requireMembers, String reminderMode) {
    Map<String, Object> form = store.one("SELECT revision FROM rm_demand_form WHERE form_key='A'");
    forms.configure(
        "A",
        body(
            "visibility",
            "LOGIN",
            "allowAnonymous",
            true,
            "published",
            true,
            "collectOnly",
            false,
            "revision",
            number(form.get("revision")),
            "roundMode",
            mode,
            "roundPeriod",
            period,
            "roundEndTime",
            end,
            "endTime",
            end,
            "reminderMode",
            reminderMode,
            "requireMembers",
            requireMembers),
        1L);
  }

  private void saveRequired(Object... subjects) {
    List<Map<String, Object>> list = new ArrayList<>();
    for (int i = 0; i + 1 < subjects.length; i += 2)
      list.add(body("type", subjects[i], "id", String.valueOf(subjects[i + 1])));
    required.save("A", body("subjects", list, "requireMembers", false), 1L);
  }

  private long countNotice(long userId, String kind) {
    return store.count(
        "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=? AND kind=?", userId, kind);
  }

  private String noticeContent(long userId, String demandId) {
    Map<String, Object> row =
        store.one(
            "SELECT content FROM rm_demand_notice WHERE user_id=? AND kind=? AND demand_id=?",
            userId,
            DemandNotices.NEW_DEMAND,
            demandId);
    return row == null ? "" : String.valueOf(row.get("content"));
  }

  private String demandTime(String demandId) {
    Map<String, Object> row =
        store.one(
            "SELECT CONCAT('', create_time) AS submitted_at FROM rm_demand WHERE id=?", demandId);
    String text = row == null ? "" : String.valueOf(row.get("submittedAt"));
    return text.length() >= 16 ? text.substring(0, 16) : text;
  }

  @Test
  void requiredSourcesUnionUsersDepartmentsAndMembers() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D1'),(20,'D2')");
    configureRound("SINGLE", null, in(3600000), false, "DEFAULT");
    saveRequired("USER", 20, "DEPT", "D1");
    Map<String, Object> settings = required.settings("A", 1L);
    List<Map<String, Object>> members = (List<Map<String, Object>>) settings.get("members");
    assertEquals(2, members.size());
    Map<Long, Map<String, Object>> byId = new LinkedHashMap<>();
    for (Map<String, Object> member : members) byId.put(number(member.get("userId")), member);
    assertTrue(((List<?>) byId.get(10L).get("sources")).contains("DEPT"));
    assertTrue(((List<?>) byId.get(20L).get("sources")).containsAll(Arrays.asList("USER", "DEPT")));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_acl WHERE form_key='A' AND user_id=20 AND required=TRUE AND can_fill=TRUE"));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_acl_dept WHERE form_key='A' AND dept_key='D1' AND required=TRUE AND can_fill=TRUE"));

    create(9001, 20L, false);
    create(9002, 10L, true);
    settings = required.settings("A", 1L);
    Map<String, Object> stats = (Map<String, Object>) settings.get("stats");
    assertEquals(2L, number(stats.get("total")));
    assertEquals(1L, number(stats.get("submitted")));
    assertEquals(1L, number(stats.get("pending")));
    assertEquals(1L, number(stats.get("anonymous")));
    assertTrue(flag(required.employeeState("A", 20L).get("submitted")));
    assertTrue(flag(required.employeeState("A", 10L).get("required")));
    assertFalse(flag(required.employeeState("A", 10L).get("submitted")));
    assertFalse(flag(required.employeeState("A", 30L).get("required")));
  }

  @Test
  void periodicRoundAdvancesAndResetsSubmissionWindow() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D1')");
    configureRound("PERIODIC", "MONTH", in(3600000), false, "DEFAULT");
    saveRequired("USER", 10);
    create(9010, 10L, false);
    assertEquals(1L, number(((Map<String, Object>) required.settings("A", 1L).get("stats")).get("submitted")));
    Timestamp past = new Timestamp(System.currentTimeMillis());
    jdbc.update(
        "UPDATE rm_demand_form SET round_start_time=?,round_end_time=? WHERE form_key='A'",
        new Timestamp(past.getTime() - 86400000L),
        past);
    Map<String, Object> form = rounds.advance("A");
    assertEquals(2L, number(form.get("roundNo")));
    assertEquals(
        past.getTime() / 1000, ((Timestamp) form.get("roundStartTime")).getTime() / 1000);
    assertEquals(0L, number(((Map<String, Object>) required.settings("A", 1L).get("stats")).get("submitted")));
  }

  @Test
  void singleRoundDeadlineStopsSubmission() {
    configureRound("SINGLE", null, in(3600000), false, "DEFAULT");
    jdbc.update(
        "UPDATE rm_demand_form SET round_start_time=?,round_end_time=?,end_time=? WHERE form_key='A'",
        new Timestamp(System.currentTimeMillis() - 7200000L),
        new Timestamp(System.currentTimeMillis() - 1000L),
        new Timestamp(System.currentTimeMillis() - 1000L));
    BaseException error = assertThrows(BaseException.class, () -> create(9020, 20L, false));
    assertTrue(error.getMessage().contains("该收集单已截止"));
    assertThrows(BaseException.class, () -> create(9021, 10L, true));
  }

  @Test
  void selectedRequiredMembersAutoGrantFill() {
    Map<String, Object> form = store.one("SELECT revision FROM rm_demand_form WHERE form_key='A'");
    forms.configure(
        "A",
        body(
            "visibility",
            "SELECTED",
            "allowAnonymous",
            false,
            "published",
            true,
            "collectOnly",
            false,
            "revision",
            number(form.get("revision")),
            "roundMode",
            "SINGLE",
            "roundEndTime",
            in(3600000),
            "reminderMode",
            "DEFAULT",
            "requireMembers",
            false),
        1L);
    saveRequired("USER", 60);
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_acl WHERE form_key='A' AND user_id=60 AND can_fill=TRUE"));
    assertTrue(access.canFill(access.form("A"), 60L));
  }

  @Test
  void requiredSettingsRequireManager() {
    assertThrows(BaseException.class, () -> required.settings("A", 30L));
  }

  @Test
  void remindersFollowModeAndDedupePerDay() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D1')");
    LocalDate today = LocalDate.of(2026, 12, 10);
    Timestamp end =
        Timestamp.from(
            today.plusDays(1).atTime(10, 0).atZone(rounds.zone()).toInstant());
    configureRound("SINGLE", null, end, false, "DEFAULT");
    saveRequired("USER", 10);
    assertEquals(1, reminders.remind(today));
    assertEquals(0, reminders.remind(today.minusDays(3)));
    assertEquals(1, reminders.remind(today));
    Map<String, Object> form = store.one("SELECT revision FROM rm_demand_form WHERE form_key='A'");
    forms.configure(
        "A",
        body(
            "visibility",
            "LOGIN",
            "allowAnonymous",
            true,
            "published",
            true,
            "collectOnly",
            false,
            "revision",
            number(form.get("revision")),
            "roundMode",
            "SINGLE",
            "roundEndTime",
            end,
            "endTime",
            end,
            "reminderMode",
            "STRONG",
            "requireMembers",
            false),
        1L);
    jdbc.update("DELETE FROM rm_demand_notice");
    assertEquals(1, reminders.remind(today.minusDays(3)));
    assertEquals(1, reminders.remind(today.minusDays(3)));
  }

  @Test
  void manualRequiredReminderRequiresManagerAndDedupesPerDay() {
    configureRound("SINGLE", null, in(3600000), false, "DEFAULT");
    saveRequired("USER", 10, "USER", 20);
    create(9001, 10L, false);
    BaseException denied =
        assertThrows(BaseException.class, () -> required.remind("A", body(), 30L));
    assertEquals(403, denied.getCode());
    assertEquals(1, reminders.remind(LocalDate.now(rounds.zone())));
    Map<String, Object> first = required.remind("A", body(), 1L);
    assertEquals(1L, number(first.get("sent")));
    assertEquals(0L, number(first.get("skipped")));
    assertEquals(1L, number(first.get("pending")));
    assertEquals(1L, countNotice(20L, DemandNotices.REQUIRED_MANUAL));
    assertEquals(0L, countNotice(10L, DemandNotices.REQUIRED_MANUAL));
    Map<String, Object> notice =
        store.one(
            "SELECT title,content FROM rm_demand_notice WHERE user_id=20 AND kind=?",
            DemandNotices.REQUIRED_MANUAL);
    assertEquals("待填报提醒", notice.get("title"));
    String content = notice.get("content").toString();
    assertTrue(content.contains("人员1提醒您填报「需求征集」"));
    assertTrue(content.contains("本轮需求征集将于"));
    Map<Long, Map<String, Object>> members = new LinkedHashMap<>();
    for (Map<String, Object> member :
        (List<Map<String, Object>>) required.settings("A", 1L).get("members"))
      members.put(number(member.get("userId")), member);
    assertEquals(Boolean.TRUE, members.get(20L).get("remindedToday"));
    assertEquals(Boolean.FALSE, members.get(10L).get("remindedToday"));

    Map<String, Object> repeated = required.remind("A", body(), 1L);
    assertEquals(0L, number(repeated.get("sent")));
    assertEquals(1L, number(repeated.get("skipped")));
    assertEquals(1L, countNotice(20L, DemandNotices.REQUIRED_MANUAL));
    Map<String, Object> explicit =
        required.remind("A", body("userIds", Arrays.asList(10L, 20L, 999L)), 1L);
    assertEquals(0L, number(explicit.get("sent")));
    assertEquals(3L, number(explicit.get("skipped")));
    assertEquals(1L, countNotice(20L, DemandNotices.REQUIRED_MANUAL));

    jdbc.update(
        "UPDATE rm_demand_notice SET create_time=? WHERE user_id=20 AND kind=?",
        new Timestamp(System.currentTimeMillis() - 86400000L),
        DemandNotices.REQUIRED_MANUAL);
    Map<String, Object> nextDay = required.remind("A", body(), 1L);
    assertEquals(1L, number(nextDay.get("sent")));
    assertEquals(2L, countNotice(20L, DemandNotices.REQUIRED_MANUAL));
  }

  @Test
  void manualRequiredReminderValidatesStateAndTargets() {
    configureRound("SINGLE", null, in(3600000), false, "DEFAULT");
    saveRequired("USER", 10, "USER", 20, "USER", 30);
    assertThrows(
        BaseException.class,
        () -> required.remind("A", body("userIds", Collections.singletonList("bad")), 1L));
    Map<String, Object> single =
        required.remind("A", body("userIds", Collections.singletonList(10L)), 1L);
    assertEquals(1L, number(single.get("sent")));
    assertEquals(0L, number(single.get("skipped")));
    assertEquals(3L, number(single.get("pending")));
    assertEquals(1L, countNotice(10L, DemandNotices.REQUIRED_MANUAL));
    assertEquals(0L, countNotice(20L, DemandNotices.REQUIRED_MANUAL));

    jdbc.update("UPDATE rm_demand_form SET voided=TRUE WHERE form_key='A'");
    BaseException voided =
        assertThrows(BaseException.class, () -> required.remind("A", body(), 1L));
    assertEquals(409, voided.getCode());
    jdbc.update("UPDATE rm_demand_form SET voided=FALSE,published=FALSE WHERE form_key='A'");
    BaseException unpublished =
        assertThrows(BaseException.class, () -> required.remind("A", body(), 1L));
    assertEquals(409, unpublished.getCode());
    jdbc.update("UPDATE rm_demand_form SET published=TRUE,end_time=? WHERE form_key='A'", in(-60000));
    BaseException expired =
        assertThrows(BaseException.class, () -> required.remind("A", body(), 1L));
    assertEquals(409, expired.getCode());
    jdbc.update("UPDATE rm_demand_form SET end_time=? WHERE form_key='A'", in(3600000));
    create(9002, 20L, false);
    create(9003, 30L, false);
    create(9004, 10L, false);
    BaseException none =
        assertThrows(BaseException.class, () -> required.remind("A", body(), 1L));
    assertEquals(409, none.getCode());
  }

  @Test
  void singleRoundUsesWholeEndAndReminderNoneSkips() {
    Timestamp end = in(3600000);
    configureRound("SINGLE", null, end, false, "NONE");
    Map<String, Object> form =
        store.one(
            "SELECT round_mode,round_end_time,round_start_time,end_time FROM rm_demand_form WHERE form_key='A'");
    assertEquals("SINGLE", form.get("roundMode"));
    assertNull(form.get("roundEndTime"));
    assertNotNull(form.get("roundStartTime"));
    assertEquals(end.toInstant(), rounds.roundDeadline(form).toInstant());

    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D1')");
    saveRequired("USER", 10);
    assertEquals(0, reminders.remind(LocalDate.now()));
    assertEquals("NONE", required.settings("A", 1L).get("reminderMode"));
  }

  @Test
  void historicalSingleRoundEndStillActsAsDeadlineAndSurvivesSave() {
    configureRound("SINGLE", null, in(3600000), false, "DEFAULT");
    Timestamp legacy = in(1800000);
    jdbc.update(
        "UPDATE rm_demand_form SET end_time=NULL,round_end_time=? WHERE form_key='A'", legacy);
    Map<String, Object> form =
        store.one(
            "SELECT round_mode,round_end_time,end_time FROM rm_demand_form WHERE form_key='A'");
    assertEquals(legacy.toInstant(), rounds.roundDeadline(form).toInstant());

    Map<String, Object> current = store.one("SELECT revision FROM rm_demand_form WHERE form_key='A'");
    forms.configure(
        "A",
        body(
            "visibility",
            "LOGIN",
            "allowAnonymous",
            true,
            "published",
            true,
            "collectOnly",
            false,
            "revision",
            number(current.get("revision")),
            "roundMode",
            "SINGLE",
            "reminderMode",
            "DEFAULT"),
        1L);
    Map<String, Object> saved =
        store.one("SELECT round_end_time,end_time FROM rm_demand_form WHERE form_key='A'");
    assertNull(saved.get("roundEndTime"));
    assertEquals(legacy.toInstant(), ((Timestamp) saved.get("endTime")).toInstant());
  }

  @Test
  void selectedVisibilityBackfillsRequiredCanFill() {
    configureRound("SINGLE", null, in(3600000), false, "DEFAULT");
    forms.member("A", 10L, body("canFill", false, "required", true), 1L);
    jdbc.update("UPDATE rm_demand_acl SET can_fill=FALSE WHERE form_key='A' AND user_id=10");
    Map<String, Object> current = store.one("SELECT revision FROM rm_demand_form WHERE form_key='A'");
    forms.configure(
        "A",
        body(
            "visibility",
            "SELECTED",
            "allowAnonymous",
            false,
            "published",
            true,
            "collectOnly",
            false,
            "revision",
            number(current.get("revision")),
            "roundMode",
            "SINGLE",
            "reminderMode",
            "DEFAULT"),
        1L);
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_acl WHERE form_key='A' AND user_id=10 AND required=TRUE AND can_fill=TRUE"));
  }

  @Test
  void legacyPeriodicWithoutAnchorKeepsRunningRound() {
    configureRound("PERIODIC", "MONTH", in(3600000), false, "DEFAULT");
    Timestamp roundStart = in(1000);
    Timestamp roundEnd = in(7200000);
    jdbc.update(
        "UPDATE rm_demand_form SET round_day=NULL,round_no=3,round_start_time=?,round_end_time=? WHERE form_key='A'",
        roundStart,
        roundEnd);
    Map<String, Object> current = store.one("SELECT revision FROM rm_demand_form WHERE form_key='A'");
    forms.configure(
        "A",
        body(
            "visibility",
            "LOGIN",
            "allowAnonymous",
            true,
            "published",
            true,
            "collectOnly",
            false,
            "revision",
            number(current.get("revision")),
            "roundMode",
            "PERIODIC",
            "roundPeriod",
            "MONTH",
            "roundDay",
            null,
            "reminderMode",
            "DEFAULT"),
        1L);
    Map<String, Object> saved =
        store.one(
            "SELECT round_no,round_start_time,round_end_time,round_day FROM rm_demand_form WHERE form_key='A'");
    assertEquals(3L, number(saved.get("roundNo")));
    assertEquals(roundEnd.getTime() / 1000, ((Timestamp) saved.get("roundEndTime")).getTime() / 1000);
    assertNull(saved.get("roundDay"));
  }

  @Test
  void periodicSaveWithoutEndTimeDoesNotPromoteRoundDeadline() {
    configureRound("PERIODIC", "MONTH", in(3600000), false, "DEFAULT");
    jdbc.update("UPDATE rm_demand_form SET end_time=NULL WHERE form_key='A'");
    Map<String, Object> current = store.one("SELECT revision FROM rm_demand_form WHERE form_key='A'");
    forms.configure(
        "A",
        body(
            "visibility",
            "LOGIN",
            "allowAnonymous",
            true,
            "published",
            true,
            "collectOnly",
            false,
            "revision",
            number(current.get("revision")),
            "roundMode",
            "PERIODIC",
            "roundPeriod",
            "MONTH",
            "reminderMode",
            "DEFAULT"),
        1L);
    Map<String, Object> saved =
        store.one("SELECT end_time FROM rm_demand_form WHERE form_key='A'");
    assertNull(saved.get("endTime"));
  }

  @Test
  void periodicAnchorsSupportDailyWeeklyMonthlyQuarterAndNegativeDay() {
    Timestamp start =
        Timestamp.from(
            java.time.LocalDateTime.of(2026, 12, 10, 10, 0).atZone(rounds.zone()).toInstant());
    assertEquals(
        java.time.LocalDateTime.of(2026, 12, 11, 10, 0),
        rounds.plusPeriod(start, "DAILY", null).toInstant().atZone(rounds.zone()).toLocalDateTime());
    assertEquals(
        java.time.LocalDateTime.of(2026, 12, 11, 10, 0),
        rounds.plusPeriod(start, "WEEKLY", 5).toInstant().atZone(rounds.zone()).toLocalDateTime());
    assertEquals(
        java.time.LocalDateTime.of(2026, 12, 31, 10, 0),
        rounds.plusPeriod(start, "MONTH", -1).toInstant().atZone(rounds.zone()).toLocalDateTime());
    assertEquals(
        java.time.LocalDateTime.of(2026, 12, 31, 10, 0),
        rounds
            .plusPeriod(start, "QUARTER", -1)
            .toInstant()
            .atZone(rounds.zone())
            .toLocalDateTime());
  }

  @Test
  void memberRequiredPersistsToAclAndLegacyTable() {
    configureRound("SINGLE", null, in(3600000), false, "DEFAULT");
    forms.member("A", 10L, body("canFill", false, "required", true), 1L);
    List<Map<String, Object>> members = forms.members("A", 1L);
    assertTrue(flag(members.get(0).get("required")));
    assertTrue(flag(members.get(0).get("canFill")));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_required WHERE form_key='A' AND subject_type='USER' AND subject_id='10'"));
    Map<String, Object> settings = required.settings("A", 1L);
    assertTrue(settings.get("subjects").toString().contains("USER"));
    assertTrue(flag(required.employeeState("A", 10L).get("required")));
    forms.member("A", 10L, body("required", false), 1L);
    assertEquals(
        0L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_required WHERE form_key='A' AND subject_type='USER' AND subject_id='10'"));
  }

  @Test
  void memberPartialUpdateKeepsUnspecifiedGrants() {
    configureRound("SINGLE", null, in(3600000), false, "DEFAULT");
    forms.member("A", 10L, body("canFill", true, "canHandle", true, "canManage", true), 1L);
    forms.member("A", 10L, body("required", true), 1L);
    Map<String, Object> row =
        store.one(
            "SELECT can_fill,can_handle,can_manage,required FROM rm_demand_acl WHERE form_key='A' AND user_id=10");
    assertTrue(flag(row.get("canFill")));
    assertTrue(flag(row.get("canHandle")));
    assertTrue(flag(row.get("canManage")));
    assertTrue(flag(row.get("required")));
  }

  @Test
  void deletedManagerDoesNotCountAsOtherManager() {
    jdbc.update(
        "INSERT INTO rm_demand_form(form_key,visibility,allow_anonymous,published) VALUES('B','LOGIN',TRUE,TRUE)");
    jdbc.update(
        "INSERT INTO rm_demand_acl(form_key,user_id,can_fill,can_handle,can_manage) VALUES('B',1,FALSE,FALSE,TRUE),('B',10,FALSE,FALSE,TRUE)");
    assertTrue(access.hasOtherManager("B", 1L, null));
    jdbc.update("UPDATE ac_user SET deleted=TRUE WHERE id=10");
    assertFalse(access.hasOtherManager("B", 1L, null));
  }

  @Test
  void businessEventsCreateNoticesForRightUsers() {
    String id = create(9030, 10L, false);
    assignTo(id, 30);
    outcome(id, "ACCEPTED", "PLANNED", "采纳说明", "");
    workflow.reply(id, "REPLY", "已安排开发", 30L);
    assertEquals(1L, countNotice(30L, DemandNotices.ASSIGN));
    assertEquals(1L, countNotice(10L, DemandNotices.RESULT));
    assertEquals(1L, countNotice(10L, DemandNotices.REPLY));
    workflow.followUp(id, "什么时候完成？", 10L);
    assertEquals(1L, countNotice(30L, DemandNotices.FOLLOWUP));
    assertEquals(1L, countNotice(50L, DemandNotices.FOLLOWUP));
    assertEquals(0L, countNotice(10L, DemandNotices.FOLLOWUP));
    assertEquals(2L, notices.unread(10L));
    notices.readAll(10L);
    assertEquals(0L, notices.unread(10L));
    assertEquals(2L, notices.unread(30L));
  }

  @Test
  void assignNoticeCarriesDeadlineAndClearsWhenHandlerReadsDemand() {
    String id = create(9031, 10L, false);
    Timestamp due = new Timestamp(System.currentTimeMillis() + 86400_000L);
    workflow.assign(id, 30L, due.toString(), revision(id), 1L);
    assertEquals(1L, countNotice(30L, DemandNotices.ASSIGN));
    Map<String, Object> notice =
        store.one(
            "SELECT content FROM rm_demand_notice WHERE user_id=30 AND kind='ASSIGN' AND demand_id=?",
            id);
    assertTrue(String.valueOf(notice.get("content")).contains("处理时限"));
    assertEquals(1L, number(access.capabilities(30L).get("noticeUnread")));
    assertEquals(1L, number(notices.list(30L, DemandNotices.ASSIGN, true, 1, 20).get("total")));
    Map<String, Object> row = store.one("SELECT public_version FROM rm_demand WHERE id=?", id);
    workflow.read("DEMAND", id, number(row.get("publicVersion")), 30L);
    assertEquals(0L, notices.unread(30L));
  }

  @Test
  void publicationNotifiesVisibleAudienceAndExcludesOperator() {
    String id = create(9040, 10L, false);
    assignTo(id, 30);
    outcome(id, "ACCEPTED", "PLANNED", "采纳说明", "");
    workflow.publish(
        id,
        body(
            "published",
            true,
            "title",
            "公示标题",
            "summary",
            "摘要",
            "content",
            "正文",
            "version",
            0),
        50L);
    assertEquals(6L, store.count("SELECT COUNT(*) FROM rm_demand_notice WHERE kind='PUBLICATION'"));
    assertEquals(0L, countNotice(50L, DemandNotices.PUBLICATION));
    assertEquals(1L, countNotice(10L, DemandNotices.PUBLICATION));
    Map<String, Object> publication =
        store.one("SELECT id,version FROM rm_demand_publication WHERE demand_id=?", id);
    workflow.archivePublication(
        publication.get("id").toString(),
        body("archived", true, "version", number(publication.get("version"))),
        50L);
    assertEquals(0L, store.count("SELECT COUNT(*) FROM rm_demand_notice WHERE kind='PUBLICATION'"));
  }

  @Test
  void noticeReadOwnershipAndCapabilities() {
    String id = create(9050, 10L, false);
    assignTo(id, 30);
    outcome(id, "ACCEPTED", "PLANNED", "采纳说明", "");
    workflow.reply(id, "REPLY", "回复内容", 30L);
    Map<String, Object> notice =
        store.one("SELECT id FROM rm_demand_notice WHERE user_id=10 AND kind='REPLY'");
    assertThrows(BaseException.class, () -> notices.read(notice.get("id").toString(), 20L));
    assertEquals(2L, number(access.capabilities(10L).get("noticeUnread")));
    notices.read(notice.get("id").toString(), 10L);
    assertEquals(1L, number(access.capabilities(10L).get("noticeUnread")));
    notices.readAll(10L);
    assertEquals(0L, number(access.capabilities(10L).get("noticeUnread")));
  }

  @Test
  void newDemandNotifiesManagersOnly() {
    create(9060, 10L, false);
    assertEquals(1L, countNotice(50L, DemandNotices.NEW_DEMAND));
    assertEquals(0L, countNotice(10L, DemandNotices.NEW_DEMAND));
  }

  @Test
  void newDemandContentIncludesFormSubmitterDepartmentTimeAndRequestNo() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D1')");
    String id = create(9063, 10L, false);
    String content = noticeContent(50L, id);
    assertTrue(content.contains("单据：需求征集"));
    assertTrue(content.contains("填报人：人员10"));
    assertTrue(content.contains("部门：总部 / 技术部"));
    assertTrue(content.matches("(?s).*时间：\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}.*"));
    assertTrue(content.contains("时间：" + demandTime(id)));
    assertTrue(content.split("\n").length >= 3);
    assertFalse(content.contains("单号："));
    assertFalse(content.contains("内容："));
  }

  @Test
  void anonymousNewDemandContentHidesIdentityAndDepartment() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D1')");
    String id = create(9064, null, true);
    String content = noticeContent(50L, id);
    assertTrue(content.contains("填报人：匿名"));
    assertFalse(content.contains("人员"));
    assertFalse(content.contains("部门："));
  }

  @Test
  void soleManagerSubmitterReceivesOwnNewDemandNotice() {
    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,user_id) VALUES('B','自管表单','测试',2,10)");
    jdbc.update(
        "INSERT INTO rm_demand_form(form_key,visibility,allow_anonymous,published) VALUES('B','LOGIN',TRUE,TRUE)");
    jdbc.update(
        "INSERT INTO rm_demand_acl(form_key,user_id,can_fill,can_handle,can_manage) VALUES('B',10,TRUE,FALSE,TRUE)");
    String id = create("B", 9061, 10L, false);
    assertEquals(1L, countNotice(10L, DemandNotices.NEW_DEMAND));
    assertEquals(
        1L,
        number(
            store
                .one(
                    "SELECT COUNT(*) AS total FROM rm_demand_notice WHERE user_id=10 AND kind=? AND demand_id=?",
                    DemandNotices.NEW_DEMAND,
                    id)
                .get("total")));
  }

  @Test
  void submitterManagerStillExcludedWhenAnotherManagerExists() {
    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,user_id) VALUES('C','协同表单','测试',2,10)");
    jdbc.update(
        "INSERT INTO rm_demand_form(form_key,visibility,allow_anonymous,published) VALUES('C','LOGIN',TRUE,TRUE)");
    jdbc.update(
        "INSERT INTO rm_demand_acl(form_key,user_id,can_fill,can_handle,can_manage) VALUES"
            + "('C',10,TRUE,FALSE,TRUE),('C',50,FALSE,FALSE,TRUE)");
    create("C", 9062, 10L, false);
    assertEquals(0L, countNotice(10L, DemandNotices.NEW_DEMAND));
    assertEquals(1L, countNotice(50L, DemandNotices.NEW_DEMAND));
  }

  @Test
  void deletingDemandHidesNoticesAndPurgeClearsThem() {
    String id = create(9070, 10L, false);
    assignTo(id, 30);
    outcome(id, "ACCEPTED", "PLANNED", "采纳说明", "");
    workflow.publish(
        id,
        body(
            "published",
            true,
            "title",
            "公示标题",
            "summary",
            "摘要",
            "content",
            "正文",
            "version",
            0),
        50L);
    long preserved =
        store.count("SELECT COUNT(*) FROM rm_demand_notice WHERE demand_id=?", id);
    assertTrue(preserved > 0);
    workflow.deleteDemand(id, revision(id), 1L);
    assertEquals(
        preserved, store.count("SELECT COUNT(*) FROM rm_demand_notice WHERE demand_id=?", id));
    assertEquals(0L, notices.unread(10L));
    assertEquals(0L, number(notices.list(10L, "", false, 1, 20).get("total")));
    workflow.purgeDemand(id, 1L);
    assertEquals(
        0L, store.count("SELECT COUNT(*) FROM rm_demand_notice WHERE demand_id=?", id));
  }

  @Test
  void manualNextRoundResetsRequiredWindow() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D1')");
    configureRound("SINGLE", null, in(3600000), false, "DEFAULT");
    saveRequired("USER", 10);
    create(9080, 10L, false);
    assertEquals(1L, number(((Map<String, Object>) required.settings("A", 1L).get("stats")).get("submitted")));
    Timestamp nextEnd = in(7200000);
    forms.nextRound("A", body("roundEndTime", nextEnd), 1L);
    Map<String, Object> form =
        store.one(
            "SELECT round_no,round_end_time,end_time FROM rm_demand_form WHERE form_key='A'");
    assertEquals(2L, number(form.get("roundNo")));
    assertNull(form.get("roundEndTime"));
    assertEquals(nextEnd.getTime() / 1000, ((Timestamp) form.get("endTime")).getTime() / 1000);
    assertEquals(0L, number(((Map<String, Object>) required.settings("A", 1L).get("stats")).get("submitted")));
  }

  private void setupLeader(long submitter, String deptKey, Long leader) {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(?,?)", submitter, deptKey);
    jdbc.update("DELETE FROM rm_demand_dept_leader WHERE dept_key=?", deptKey);
    if (leader != null)
      jdbc.update(
          "INSERT INTO rm_demand_dept_leader(dept_key,user_id,sort_no) VALUES(?,?,0)",
          deptKey,
          leader);
    jdbc.update("UPDATE rm_demand_dept SET leader_id=? WHERE dept_key=?", leader, deptKey);
  }

  private void addLeader(String deptKey, Long leader, int sortNo) {
    jdbc.update(
        "INSERT INTO rm_demand_dept_leader(dept_key,user_id,sort_no) VALUES(?,?,?)",
        deptKey,
        leader,
        sortNo);
  }

  @Test
  void entryByManagerCreatesAndProcessesDemand() {
    Map<String, Object> created =
        entry.create(
            "A",
            body(
                "submitterId", 50,
                "values", body("f1", "加装照明", "f2", "车间照明不足", "f3", "安全")),
            50L);
    String id = str(created.get("id"));
    Map<String, Object> row = store.one("SELECT * FROM rm_demand WHERE id=?", id);
    assertEquals("50", str(row.get("submitterId")));
    assertEquals("人员50", str(row.get("submitterName")));
    assertEquals("50", str(row.get("submittedBy")));
    assertEquals("NONE", str(row.get("approvalStatus")));
    assertEquals("加装照明", str(row.get("title")));
    assertNotNull(row.get("dataId"));
    Map<String, Object> detail = workflow.detail(id, 50L, null);
    assertEquals(Boolean.TRUE, detail.get("canHandle"));
    assertEquals(Boolean.TRUE, detail.get("canAssign"));
    assertEquals(Boolean.TRUE, detail.get("canPublish"));
    assertEquals("人员50", detail.get("submittedByName"));
    workflow.assign(id, 30L, revision(id), 50L);
    workflow.outcome(
        id,
        body(
            "revision", revision(id),
            "decision", "ACCEPTED",
            "progress", "PLANNED",
            "reason", "已同意",
            "completion", ""),
        50L);
    workflow.reply(id, "REPLY", "已安排实施", 50L);
    workflow.autoPublish(id, revision(id), 50L);
    assertTrue(
        flag(
            store
                .one("SELECT published FROM rm_demand_publication WHERE demand_id=?", id)
                .get("published")));
  }

  @Test
  void entryRequiresManage() {
    BaseException error =
        assertThrows(
            BaseException.class,
            () ->
                entry.create(
                    "A", body("values", body("f1", "标题", "f2", "内容")), 30L));
    assertEquals(403, error.getCode());
  }

  @Test
  void entrySearchesActiveUsersForManager() {
    List<Map<String, Object>> users = entry.users("A", "人员5", 50L);
    assertTrue(users.stream().anyMatch(user -> "50".equals(str(user.get("id")))));
    BaseException error =
        assertThrows(BaseException.class, () -> entry.users("A", "", 30L));
    assertEquals(403, error.getCode());
  }

  @Test
  void entryForAnotherSubmitterNotifiesOnlySubmitter() {
    Map<String, Object> created =
        entry.create(
            "A",
            body(
                "submitterId", 10,
                "values", body("f1", "加装照明", "f2", "车间照明不足")),
            50L);
    String id = str(created.get("id"));
    Map<String, Object> row = store.one("SELECT * FROM rm_demand WHERE id=?", id);
    assertEquals("10", str(row.get("submitterId")));
    assertEquals("人员10", str(row.get("submitterName")));
    assertEquals("50", str(row.get("submittedBy")));
    Map<String, Object> detail = workflow.detail(id, 50L, null);
    assertEquals("人员50", str(detail.get("submittedByName")));
    assertEquals("人员10", str(detail.get("submitterName")));
    Map<String, Object> notice =
        store.one(
            "SELECT title FROM rm_demand_notice WHERE user_id=? AND kind=? AND demand_id=?",
            10L,
            DemandNotices.NEW_DEMAND,
            id);
    assertNotNull(notice);
    assertEquals("管理员已为你录入需求", str(notice.get("title")));
    assertEquals(0L, countNotice(50L, DemandNotices.NEW_DEMAND));
  }

  @Test
  void entrySkipsLeaderApproval() {
    configureApprovalMode(DemandApproval.DIRECT);
    Map<String, Object> created =
        entry.create(
            "A",
            body("values", body("f1", "加装照明", "f2", "车间照明不足")),
            50L);
    String id = str(created.get("id"));
    Map<String, Object> row = store.one("SELECT * FROM rm_demand WHERE id=?", id);
    assertEquals("NONE", str(row.get("approvalStatus")));
    assertEquals(Boolean.TRUE, workflow.detail(id, 50L, null).get("canHandle"));
  }

  @Test
  void entryPreviewMapsOptionsAndReportsErrors() {
    Map<String, Object> result =
        entry.preview(
            "A",
            body(
                "rows",
                Arrays.asList(
                    body(
                        "submitter",
                        "人员10",
                        "values",
                        body("f1", "加装照明", "f2", "车间照明不足", "f3", "安全")),
                    body(
                        "submitter",
                        "不存在",
                        "values",
                        body("f1", "标题", "f2", "内容")),
                    body(
                        "submitter",
                        "人员10",
                        "values",
                        body("f1", "", "f2", "内容", "f3", "未知")))),
            50L);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
    assertEquals(3, rows.size());
    assertEquals(Boolean.TRUE, rows.get(0).get("valid"));
    assertTrue(String.valueOf(rows.get(0).get("display")).contains("安全"));
    assertEquals(Boolean.FALSE, rows.get(1).get("valid"));
    assertEquals(Boolean.FALSE, rows.get(2).get("valid"));
    assertTrue(str(rows.get(2).get("missing")).contains("需求标题"));
  }

  @Test
  void entryTemplateHasSubmitterAndFields() throws Exception {
    DemandEntry.TemplateFile file = entry.template("A", 50L);
    assertTrue(file.bytes.length > 0);
    XSSFWorkbook book =
        new XSSFWorkbook(new java.io.ByteArrayInputStream(file.bytes));
    assertEquals(2, book.getNumberOfSheets());
    assertEquals("填报人", book.getSheetAt(0).getRow(0).getCell(0).getStringCellValue());
    assertEquals("需求标题", book.getSheetAt(0).getRow(0).getCell(1).getStringCellValue());
  }

  @Test
  void entryStoresUploadedAttachments() {
    when(fields.list(any())).thenReturn(uploadItems());
    Map<String, Object> created =
        entry.create(
            "A",
            body(
                "values",
                body(
                    "f1", "加装照明",
                    "f2", "车间照明不足",
                    "f3", "安全",
                    "f5",
                        Collections.singletonList(
                            body("name", "方案.pdf", "url", "/u/synthetic/plan.pdf")),
                    "f6",
                        Collections.singletonList(
                            body("name", "现场.png", "url", "/u/synthetic/site.png")))),
            50L);
    String id = str(created.get("id"));
    String dataId =
        str(store.one("SELECT data_id FROM rm_demand WHERE id=?", id).get("dataId"));
    String original =
        str(
            store
                .one("SELECT original_data FROM fm_user_form_data WHERE id=?", dataId)
                .get("originalData"));
    assertTrue(original.contains("/u/synthetic/plan.pdf"));
    assertTrue(original.contains("方案.pdf"));
    assertTrue(original.contains("/u/synthetic/site.png"));
  }

  @Test
  void entryRejectsForeignUploadUrl() {
    when(fields.list(any())).thenReturn(uploadItems());
    BaseException error =
        assertThrows(
            BaseException.class,
            () ->
                entry.create(
                    "A",
                    body(
                        "values",
                        body(
                            "f1", "标题",
                            "f2", "内容",
                            "f5",
                                Collections.singletonList(
                                    body("name", "x.pdf", "url", "http://evil.example/x.pdf")))),
                    50L));
    assertTrue(error.getMsg().contains("附件地址无效"));
  }

  @Test
  void entryRejectsBlankRequiredUploadInBatch() {
    when(fields.list(any())).thenReturn(uploadItems());
    BaseException error =
        assertThrows(
            BaseException.class,
            () -> entry.create("A", body("values", body("f1", "标题", "f2", "内容")), 50L));
    assertTrue(error.getMsg().contains("请上传"));
    BaseException batchError =
        assertThrows(
            BaseException.class,
            () ->
                entry.create(
                    "A", body("batch", true, "values", body("f1", "标题", "f2", "内容")), 50L));
    assertTrue(batchError.getMsg().contains("请上传"));
  }

  @Test
  void entryRejectsBlankCollectionsForRequiredFields() {
    BaseException input =
        assertThrows(
            BaseException.class,
            () ->
                entry.create(
                    "A",
                    body("values", body("f1", Collections.singletonList(" "), "f2", "内容")),
                    50L));
    assertTrue(input.getMsg().contains("需求标题"));
    when(fields.list(any())).thenReturn(uploadItems());
    BaseException upload =
        assertThrows(
            BaseException.class,
            () ->
                entry.create(
                    "A",
                    body(
                        "values",
                        body(
                            "f1", "标题",
                            "f2", "内容",
                            "f5", Collections.singletonList(null))),
                    50L));
    assertTrue(upload.getMsg().contains("请上传"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void entryReportsMissingRequiredChoiceAndImageUpload() {
    List<Map<String, Object>> options = new ArrayList<>();
    options.add(body("label", "设备", "value", "1"));
    options.add(body("label", "安全", "value", "2"));
    Map<String, Object> scheme = new LinkedHashMap<>();
    scheme.put("config", body("options", options));
    List<UserFormItemEntity> items = new ArrayList<>();
    items.add(entryItem("f1", "标题", FormItemTypeEnum.INPUT, true, 1L, null));
    items.add(entryItem("f2", "内容", FormItemTypeEnum.TEXTAREA, true, 2L, null));
    items.add(entryItem("f3", "类别", FormItemTypeEnum.CHECKBOX, true, 3L, scheme));
    items.add(entryItem("f4", "现场图片", FormItemTypeEnum.IMAGE_UPLOAD, true, 4L, null));
    when(fields.list(any())).thenReturn(items);
    Map<String, Object> result =
        entry.preview(
            "A",
            body("rows", Collections.singletonList(body("values", body("f1", "标题", "f2", "内容")))),
            50L);
    List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
    assertEquals(Boolean.FALSE, rows.get(0).get("valid"));
    assertTrue(str(rows.get(0).get("errors")).contains("请填写：类别"));
    assertTrue(str(rows.get(0).get("errors")).contains("请上传：现场图片"));
    assertTrue(str(rows.get(0).get("missing")).contains("类别"));
    assertTrue(str(rows.get(0).get("missing")).contains("现场图片"));
    BaseException error =
        assertThrows(
            BaseException.class,
            () -> entry.create("A", body("values", body("f1", "标题", "f2", "内容")), 50L));
    assertTrue(error.getMsg().contains("类别"));
    assertTrue(error.getMsg().contains("现场图片"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void entryPreviewMarksBlankRequiredUpload() {
    when(fields.list(any())).thenReturn(uploadItems());
    Map<String, Object> result =
        entry.preview(
            "A",
            body("rows", Collections.singletonList(body("values", body("f1", "标题", "f2", "内容")))),
            50L);
    List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
    assertEquals(Boolean.FALSE, rows.get(0).get("valid"));
    assertTrue(str(rows.get(0).get("errors")).contains("请上传"));
    assertTrue(str(rows.get(0).get("missing")).contains("附件"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void entrySchemaSupportsUploadOnlyInDialog() {
    when(fields.list(any())).thenReturn(uploadItems());
    Map<String, Object> schema = entry.schema("A", 50L);
    List<Map<String, Object>> list = (List<Map<String, Object>>) schema.get("fields");
    Map<String, Object> upload = null;
    for (Map<String, Object> field : list) if ("f5".equals(field.get("key"))) upload = field;
    assertNotNull(upload);
    assertEquals(Boolean.TRUE, upload.get("supported"));
    assertEquals(Boolean.FALSE, upload.get("batchSupported"));
    assertEquals(Integer.valueOf(2), upload.get("limit"));
    assertEquals("", upload.get("accept"));
  }

  @Test
  void entryTemplateSkipsUploadsAndAddsDropdowns() throws Exception {
    when(fields.list(any())).thenReturn(uploadItems());
    DemandEntry.TemplateFile file = entry.template("A", 50L);
    XSSFWorkbook book = new XSSFWorkbook(new java.io.ByteArrayInputStream(file.bytes));
    assertEquals(2, book.getNumberOfSheets());
    XSSFSheet sheet = book.getSheetAt(0);
    assertEquals("填报人", sheet.getRow(0).getCell(0).getStringCellValue());
    assertEquals("类别", sheet.getRow(0).getCell(3).getStringCellValue());
    assertEquals("多选类别", sheet.getRow(0).getCell(4).getStringCellValue());
    assertEquals(5, sheet.getRow(0).getLastCellNum());
    assertFalse(sheet.getDataValidations().isEmpty());
    boolean multiDropdown = false;
    for (DataValidation validation : sheet.getDataValidations()) {
      org.apache.poi.ss.util.CellRangeAddressList regions = validation.getRegions();
      if (regions.getCellRangeAddress(0).getFirstColumn() == 4) {
        multiDropdown = true;
        assertEquals("多选可填多个", validation.getPromptBoxTitle());
        assertTrue(validation.getPromptBoxText().contains("逗号"));
      }
    }
    assertTrue(multiDropdown, "多选列应有下拉提示");
  }

  @Test
  @SuppressWarnings("unchecked")
  void entrySkipsRequiredChoiceWithoutOptions() throws Exception {
    List<UserFormItemEntity> items = new ArrayList<>();
    items.add(entryItem("f1", "标题", FormItemTypeEnum.INPUT, true, 1L, null));
    items.add(entryItem("f2", "内容", FormItemTypeEnum.TEXTAREA, true, 2L, null));
    items.add(entryItem("f3", "动态多选", FormItemTypeEnum.CHECKBOX, true, 3L, null));
    when(fields.list(any())).thenReturn(items);
    Map<String, Object> schema = entry.schema("A", 50L);
    Map<String, Object> dynamic = null;
    for (Map<String, Object> field : (List<Map<String, Object>>) schema.get("fields"))
      if ("f3".equals(field.get("key"))) dynamic = field;
    assertNotNull(dynamic);
    assertEquals(Boolean.FALSE, dynamic.get("supported"));
    assertEquals(Boolean.FALSE, dynamic.get("batchSupported"));
    Map<String, Object> created =
        entry.create("A", body("values", body("f1", "标题", "f2", "内容")), 50L);
    assertNotNull(created.get("id"));
    DemandEntry.TemplateFile file = entry.template("A", 50L);
    XSSFWorkbook book = new XSSFWorkbook(new java.io.ByteArrayInputStream(file.bytes));
    assertEquals(3, book.getSheetAt(0).getRow(0).getLastCellNum());
  }

  @Test
  void entryMatchesWholeMultiLabelWithSeparator() {
    List<Map<String, Object>> options = new ArrayList<>();
    options.add(body("label", "薪酬，福利", "value", "1"));
    options.add(body("label", "环境", "value", "2"));
    Map<String, Object> scheme = new LinkedHashMap<>();
    scheme.put("config", body("options", options));
    List<UserFormItemEntity> items = new ArrayList<>();
    items.add(entryItem("f1", "标题", FormItemTypeEnum.INPUT, true, 1L, null));
    items.add(entryItem("f2", "内容", FormItemTypeEnum.TEXTAREA, true, 2L, null));
    items.add(entryItem("f3", "改善方向", FormItemTypeEnum.CHECKBOX, true, 3L, scheme));
    when(fields.list(any())).thenReturn(items);
    Map<String, Object> created =
        entry.create(
            "A",
            body("values", body("f1", "标题", "f2", "内容", "f3", "薪酬，福利")),
            50L);
    String id = str(created.get("id"));
    String dataId =
        str(store.one("SELECT data_id FROM rm_demand WHERE id=?", id).get("dataId"));
    String original =
        str(
            store
                .one("SELECT original_data FROM fm_user_form_data WHERE id=?", dataId)
                .get("originalData"));
    assertTrue(original.contains("薪酬，福利"));
    assertTrue(original.contains("\"f3\":[\"1\"]") || original.contains("[\"1\"]"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void entryStoresMultipleImageSelectOptions() {
    List<Map<String, Object>> options = new ArrayList<>();
    options.add(body("label", "现场一", "value", "p1"));
    options.add(body("label", "现场二", "value", "p2"));
    Map<String, Object> scheme = new LinkedHashMap<>();
    scheme.put("multiple", true);
    scheme.put("config", body("options", options));
    List<UserFormItemEntity> items = new ArrayList<>();
    items.add(entryItem("f1", "标题", FormItemTypeEnum.INPUT, true, 1L, null));
    items.add(entryItem("f2", "内容", FormItemTypeEnum.TEXTAREA, true, 2L, null));
    items.add(entryItem("f3", "现场照片", FormItemTypeEnum.IMAGE_SELECT, true, 3L, scheme));
    when(fields.list(any())).thenReturn(items);
    Map<String, Object> schema = entry.schema("A", 50L);
    Map<String, Object> field = null;
    for (Map<String, Object> item : (List<Map<String, Object>>) schema.get("fields"))
      if ("f3".equals(item.get("key"))) field = item;
    assertNotNull(field);
    assertEquals(Boolean.TRUE, field.get("multiple"));
    assertEquals(2, ((List<?>) field.get("options")).size());
    Map<String, Object> created =
        entry.create(
            "A",
            body("values", body("f1", "标题", "f2", "内容", "f3", "现场一,现场二")),
            50L);
    String id = str(created.get("id"));
    String dataId =
        str(store.one("SELECT data_id FROM rm_demand WHERE id=?", id).get("dataId"));
    String original =
        str(
            store
                .one("SELECT original_data FROM fm_user_form_data WHERE id=?", dataId)
                .get("originalData"));
    assertTrue(original.contains("\"f3\":[\"p1\",\"p2\"]"));
    assertTrue(original.contains("现场一"));
    assertTrue(original.contains("现场二"));
  }

  @Test
  void entryRejectsMissingRequiredAndVoidedCollection() {
    BaseException missing =
        assertThrows(
            BaseException.class,
            () -> entry.create("A", body("values", body("f2", "只有内容")), 50L));
    assertTrue(missing.getMsg().contains("需求标题"));
    jdbc.update("UPDATE rm_demand_form SET voided=TRUE WHERE form_key='A'");
    assertThrows(
        BaseException.class,
        () ->
            entry.create(
                "A", body("values", body("f1", "标题", "f2", "内容")), 50L));
  }

  @Test
  void entrySchemaReturnsOptions() {
    Map<String, Object> schema = entry.schema("A", 50L);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> fields = (List<Map<String, Object>>) schema.get("fields");
    assertEquals(3, fields.size());
    Map<String, Object> radio = null;
    for (Map<String, Object> field : fields) if ("f3".equals(field.get("key"))) radio = field;
    assertNotNull(radio);
    assertEquals("RADIO", radio.get("type"));
    @SuppressWarnings("unchecked")
    List<Map<String, String>> options = (List<Map<String, String>>) radio.get("options");
    assertEquals(2, options.size());
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> stepOf(String id, Long userId, String code) {
    Map<String, Object> detail =
        code == null ? workflow.detail(id, userId, null) : workflow.detail(id, null, code);
    Map<String, Object> step = (Map<String, Object>) detail.get("nextStep");
    assertNotNull(step);
    return step;
  }

  private void assertStep(
      Map<String, Object> step,
      String key,
      String label,
      String detail,
      String tone,
      boolean terminal) {
    assertEquals(key, step.get("key"));
    assertEquals(label, step.get("label"));
    assertEquals(detail, step.get("detail"));
    assertEquals(tone, step.get("tone"));
    assertEquals(terminal, step.get("terminal"));
  }

  @Test
  void formManagerNamesListCreatorAndExplicitActiveManagersOnly() {
    jdbc.update(
        "INSERT INTO ac_user(id,name,deleted) VALUES(51,'A管理员',FALSE),(52,'B管理员',FALSE),(53,'离职管理员',TRUE)");
    jdbc.update(
        "INSERT INTO rm_demand_acl(form_key,user_id,can_manage) VALUES('A',51,TRUE),('A',52,TRUE),('A',53,TRUE)");
    jdbc.update(
        "INSERT INTO rm_demand_acl_dept(form_key,dept_key,can_manage) VALUES('A','D1',TRUE)");
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(20,'D1')");
    properties.getAdminIds().add(60L);
    List<String> expected = Arrays.asList("人员1", "A管理员", "B管理员", "人员50");
    assertEquals(expected, forms.list(null, false).get(0).get("managerNames"));
    assertEquals(expected, forms.list(50L, true).get(0).get("managerNames"));
    assertEquals(expected, forms.info("A", 10L).get("managerNames"));
    assertEquals(expected, forms.info("A", null).get("managerNames"));
    // 停用创建人不再展示；已删除收集单的入口与填写元数据不返回名单。
    jdbc.update("UPDATE ac_user SET deleted=TRUE WHERE id=1");
    assertEquals(
        Arrays.asList("A管理员", "B管理员", "人员50"),
        forms.info("A", 10L).get("managerNames"));
    forms.deleteCollection("A", 1L);
    assertFalse(forms.info("A", null).containsKey("managerNames"));
    assertFalse(forms.info("A", 10L).containsKey("managerNames"));
  }

  @Test
  void nextStepFollowsHandlingStates() {
    Timestamp due = Timestamp.valueOf(LocalDateTime.now().plusDays(2).withNano(0));
    Timestamp next = Timestamp.valueOf(LocalDateTime.now().plusDays(5).withNano(0));
    String id = create(3001, 10L, false);
    assertStep(
        stepOf(id, 50L, null), "ASSIGN", "待单据管理员分派经办人", null, "info", false);
    assertStep(stepOf(id, 10L, null), "ASSIGN", "等待单据管理员处理", null, "info", false);
    workflow.assign(id, 30L, due.toString(), revision(id), 1L);
    assertStep(stepOf(id, 50L, null), "HANDLE", "待经办人处理", "经办人：人员30", "info", false);
    assertStep(stepOf(id, 10L, null), "HANDLE", "等待经办人处理", null, "info", false);
    workflow.applyExtension(id, next.toString(), "需要延期", 30L);
    assertStep(
        stepOf(id, 50L, null),
        "EXTENSION",
        "待单据管理员审批延期",
        "经办人：人员30",
        "warning",
        false);
    assertStep(stepOf(id, 10L, null), "HANDLE", "等待经办人处理", null, "info", false);
    workflow.decideExtension(id, false, "不同意", revision(id), 50L);
    workflow.followUp(id, "何时处理", 10L);
    assertStep(
        stepOf(id, 50L, null), "FOLLOWUP", "待回复填报者追问", null, "warning", false);
    assertStep(stepOf(id, 10L, null), "FOLLOWUP", "等待回复追问", null, "warning", false);
    workflow.reply(id, "REPLY", "正在处理", 30L);
    outcome(id, "ACCEPTED", "PLANNED", "采纳", "");
    assertStep(
        stepOf(id, 50L, null),
        "IMPLEMENT",
        "待经办人推进实施",
        "经办人：人员30 · 待实施",
        "info",
        false);
    assertStep(
        stepOf(id, 10L, null), "IMPLEMENT", "等待实施进展更新", null, "info", false);
    outcome(id, "ACCEPTED", "IN_PROGRESS", "实施中", "");
    assertStep(
        stepOf(id, 50L, null),
        "IMPLEMENT",
        "待经办人推进实施",
        "经办人：人员30 · 实施中",
        "info",
        false);
    outcome(id, "ACCEPTED", "COMPLETED", "实施中", "完成");
    assertStep(
        stepOf(id, 50L, null),
        "PUBLISH",
        "待发布公示或选择不公示",
        null,
        "warning",
        false);
    assertStep(
        stepOf(id, 10L, null), "COMPLETED", "已完成，流程结束", null, "success", true);
    workflow.skipPublication(id, revision(id), 50L);
    assertStep(
        stepOf(id, 50L, null), "COMPLETED", "已完成，流程结束", null, "success", true);

    String deferred = create(3002, 10L, false);
    assignTo(deferred, 30);
    outcome(deferred, "DEFERRED", "NONE", "暂缓", "");
    assertStep(
        stepOf(deferred, 50L, null),
        "DEFERRED",
        "已暂缓，待经办人后续跟进",
        "经办人：人员30",
        "info",
        false);
    assertStep(
        stepOf(deferred, 10L, null),
        "DEFERRED",
        "已暂缓，等待后续处理",
        null,
        "info",
        false);

    String rejected = create(3003, 10L, false);
    assignTo(rejected, 30);
    outcome(rejected, "REJECTED", "NONE", "不采纳", "");
    assertStep(
        stepOf(rejected, 50L, null), "REJECTED", "不采纳，流程结束", null, "muted", true);
    assertStep(
        stepOf(rejected, 10L, null), "REJECTED", "不采纳，流程结束", null, "muted", true);

    String published = create(3004, 10L, false);
    assignTo(published, 30);
    outcome(published, "ACCEPTED", "COMPLETED", "采纳", "完成");
    workflow.publish(published, body("published", true, "version", 0), 50L);
    assertStep(
        stepOf(published, 50L, null), "COMPLETED", "已完成，流程结束", null, "success", true);

    jdbc.update("UPDATE rm_demand_form SET collect_only=TRUE WHERE form_key='A'");
    String collectOnly = create(3005, 10L, false);
    assertStep(
        stepOf(collectOnly, 50L, null),
        "COLLECT_ONLY",
        "仅收集信息，无需后续处理",
        null,
        "muted",
        true);
    assertStep(
        stepOf(collectOnly, 10L, null),
        "COLLECT_ONLY",
        "仅收集信息，无需后续处理",
        null,
        "muted",
        true);
  }

  @Test
  void nextStepHidesInternalHandlingFromAnonymousQuery() {
    String anonymous = create(3101, null, true);
    String code = token();
    jdbc.update("UPDATE rm_demand SET query_hash=? WHERE id=?", hash(code), anonymous);
    assertStep(
        stepOf(anonymous, null, code), "ASSIGN", "等待单据管理员处理", null, "info", false);
    Timestamp due = Timestamp.valueOf(LocalDateTime.now().plusDays(2).withNano(0));
    workflow.assign(anonymous, 30L, due.toString(), revision(anonymous), 1L);
    assertStep(
        stepOf(anonymous, null, code), "HANDLE", "等待经办人处理", null, "info", false);
    Timestamp next = Timestamp.valueOf(LocalDateTime.now().plusDays(5).withNano(0));
    workflow.applyExtension(anonymous, next.toString(), "需要延期", 30L);
    assertStep(
        stepOf(anonymous, null, code), "HANDLE", "等待经办人处理", null, "info", false);
    assertStep(
        stepOf(anonymous, 50L, null),
        "EXTENSION",
        "待单据管理员审批延期",
        "经办人：人员30",
        "warning",
        false);
  }

  @Test
  void nextStepFollowsApprovalModesAndRejectedState() {
    setupLeader(10L, "D1", 20L);
    configureApprovalMode("DIRECT");
    String id = create(3201, 10L, false);
    assertStep(
        stepOf(id, 50L, null), "APPROVAL", "待部门主管审批", "人员20", "warning", false);
    assertStep(
        stepOf(id, 10L, null), "APPROVAL", "待部门主管审批", "人员20", "warning", false);
    approval.decide(
        id, body("decision", "APPROVE", "comment", "同意", "revision", revision(id)), 20L);
    assertStep(
        stepOf(id, 50L, null), "ASSIGN", "待单据管理员分派经办人", null, "info", false);
    assertStep(stepOf(id, 10L, null), "ASSIGN", "等待单据管理员处理", null, "info", false);

    String rejected = create(3202, 10L, false);
    approval.decide(
        rejected,
        body("decision", "REJECT", "comment", "不采纳", "revision", revision(rejected)),
        20L);
    assertStep(
        stepOf(rejected, 50L, null),
        "APPROVAL_REJECTED",
        "部门主管已驳回，流程结束",
        null,
        "danger",
        true);
    assertStep(
        stepOf(rejected, 10L, null),
        "APPROVAL_REJECTED",
        "部门主管已驳回，流程结束",
        null,
        "danger",
        true);

    jdbc.update("DELETE FROM rm_demand_user_dept WHERE user_id=10");
    setupLeader(10L, "D2", 30L);
    jdbc.update("DELETE FROM rm_demand_dept_leader WHERE dept_key='D1'");
    addLeader("D1", 20L, 0);
    configureApprovalMode("HIERARCHY");
    String hierarchy = create(3203, 10L, false);
    assertStep(
        stepOf(hierarchy, 50L, null),
        "APPROVAL",
        "待第1/2级主管审批",
        "总部 / 技术部 / 研发组 · 人员30",
        "warning",
        false);
    approval.decide(
        hierarchy, body("decision", "APPROVE", "comment", "组内同意", "revision", revision(hierarchy)), 30L);
    assertStep(
        stepOf(hierarchy, 50L, null),
        "APPROVAL",
        "待第2/2级主管审批",
        "总部 / 技术部 · 人员20",
        "warning",
        false);
    approval.decide(
        hierarchy, body("decision", "APPROVE", "comment", "部门同意", "revision", revision(hierarchy)), 20L);
    assertStep(
        stepOf(hierarchy, 50L, null), "ASSIGN", "待单据管理员分派经办人", null, "info", false);
  }

  private void configureApproval(boolean required) {
    configureApprovalMode(required ? "DIRECT" : "NONE");
  }

  private static String str(Object value) {
    return value == null ? "" : value.toString();
  }

  private void configureApprovalMode(String mode) {
    Map<String, Object> form = store.one("SELECT revision FROM rm_demand_form WHERE form_key='A'");
    forms.configure(
        "A",
        body(
            "visibility",
            "LOGIN",
            "allowAnonymous",
            false,
            "published",
            true,
            "collectOnly",
            false,
            "revision",
            number(form.get("revision")),
            "roundMode",
            "NONE",
            "reminderMode",
            "DEFAULT",
            "requireMembers",
            false,
            "approvalMode",
            mode,
            "requiresLeaderApproval",
            !"NONE".equals(mode)),
        1L);
  }

  private List<Map<String, Object>> listScope(long userId, String scope) {
    return (List<Map<String, Object>>)
        workflow.list(userId, scope, "", "", "", "", "", "", "", 1, 20).get("rows");
  }

  private List<Map<String, Object>> listStatus(long userId, String scope, String status) {
    return (List<Map<String, Object>>)
        workflow.list(userId, scope, status, "", "", "", "", "", "", "", 1, 20).get("rows");
  }

  private List<Map<String, Object>> listDecision(
      long userId, String scope, String status, String decision) {
    return (List<Map<String, Object>>)
        workflow.list(userId, scope, status, "", decision, "", "", "", "", "", 1, 20).get("rows");
  }

  /** 待我处理页签口径：view=pending/handled，null 为全部。 */
  private List<Map<String, Object>> listView(long userId, String scope, String view) {
    return (List<Map<String, Object>>)
        workflow
            .list(userId, scope, "all", "", "", "", "", "", "", "", null, view, 1, 20)
            .get("rows");
  }

  private List<String> rowIds(List<Map<String, Object>> rows) {
    List<String> ids = new ArrayList<>();
    for (Map<String, Object> row : rows) ids.add(str(row.get("id")));
    return ids;
  }

  private void assignAs(String id, long handler, long operator) {
    workflow.assign(id, handler, revision(id), operator);
  }

  @Test
  void leaderApprovalSubmitApproveAndNotify() {
    setupLeader(10L, "D1", 20L);
    configureApproval(true);
    String id = create(9100, 10L, false);
    Map<String, Object> row =
        store.one("SELECT approval_status,approval_leader_id FROM rm_demand WHERE id=?", id);
    assertEquals("PENDING", row.get("approvalStatus"));
    assertEquals(20L, number(row.get("approvalLeaderId")));
    assertEquals(1L, countNotice(20L, DemandNotices.APPROVAL));
    assertEquals(0L, countNotice(50L, DemandNotices.NEW_DEMAND));
    assertEquals(1L, number(access.capabilities(20L).get("approvalPending")));
    assertTrue(flag(access.capabilities(20L).get("approver")));
    assertEquals(1, listScope(20L, "approval").size());
    assertTrue(listScope(50L, "pending").isEmpty());
    Map<String, Object> leaderDetail = workflow.detail(id, 20L, null);
    assertTrue(flag(leaderDetail.get("canApprove")));
    assertFalse(flag(leaderDetail.get("canViewTable")));
    assertFalse(flag(workflow.detail(id, 10L, null).get("canFollowUp")));
    BaseException gate = assertThrows(BaseException.class, () -> assignAs(id, 30, 50));
    assertTrue(gate.getMessage().contains("待部门主管审批"));
    approval.decide(
        id, body("decision", "APPROVE", "comment", "同意", "revision", revision(id)), 20L);
    assertEquals(
        "APPROVED",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
    assertEquals(1L, countNotice(10L, DemandNotices.APPROVAL_RESULT));
    assertEquals(1L, countNotice(50L, DemandNotices.NEW_DEMAND));
    String approvedContent = noticeContent(50L, id);
    assertTrue(approvedContent.contains("单据：需求征集"));
    assertTrue(approvedContent.contains("填报人：人员10"));
    assertTrue(approvedContent.contains("时间：" + demandTime(id)));
    assertEquals(0L, number(access.capabilities(20L).get("approvalPending")));
    assertEquals(0, listScope(20L, "approval").size());
    assertEquals(1, listScope(50L, "pending").size());
    assignTo(id, 30);
    assertEquals(1L, countNotice(30L, DemandNotices.ASSIGN));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_message WHERE demand_id=? AND kind='EVENT' AND content LIKE '%审批完成%'",
            id));
  }

  @Test
  void leaderRejectEndsDemandAndRequiresComment() {
    setupLeader(10L, "D1", 20L);
    configureApproval(true);
    String id = create(9110, 10L, false);
    assertThrows(
        BaseException.class,
        () ->
            approval.decide(
                id, body("decision", "REJECT", "comment", "", "revision", revision(id)), 20L));
    approval.decide(
        id, body("decision", "REJECT", "comment", "信息不足", "revision", revision(id)), 20L);
    assertEquals(
        "REJECTED",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
    assertEquals(1L, countNotice(10L, DemandNotices.APPROVAL_RESULT));
    assertEquals(0L, countNotice(50L, DemandNotices.NEW_DEMAND));
    assertTrue(listScope(50L, "pending").isEmpty());
    BaseException gate = assertThrows(BaseException.class, () -> assignAs(id, 30, 50));
    assertTrue(gate.getMessage().contains("审批未通过"));
    assertFalse(flag(workflow.detail(id, 10L, null).get("canFollowUp")));
    assertEquals(0L, number(access.capabilities(20L).get("approvalPending")));
  }

  @Test
  void approvalRejectedMovesToClosedAndShowsActedLeader() {
    setupLeader(10L, "D1", 20L);
    configureApproval(true);
    String id = create(9115, 10L, false);
    addLeader("D1", 30L, 1);
    approval.decide(
        id, body("decision", "REJECT", "comment", "信息不足", "revision", revision(id)), 30L);
    assertEquals(
        "REJECTED",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
    // 审批驳回不再计入未完结与待办数，归入已完结并保留在全部。
    assertTrue(listStatus(50L, "table", "open").isEmpty());
    assertEquals(1, listStatus(50L, "table", "closed").size());
    assertEquals(1, listStatus(50L, "table", "all").size());
    Map<String, Object> summary = workflow.summary(50L, "table").get(0);
    assertEquals(0L, number(summary.get("pending")));
    // 列表行返回审批状态，前端据此在采纳结果列显示“已驳回”。
    assertEquals(
        "REJECTED", listStatus(50L, "table", "all").get(0).get("approvalStatus"));
    // 采纳结果筛选：已驳回与待评估互斥。
    assertEquals(1, listDecision(50L, "table", "all", "APPROVAL_REJECTED").size());
    assertTrue(listDecision(50L, "table", "all", "PENDING").isEmpty());
    // 审批记录同时展示提交时主管与实际处理的主管。
    Map<String, Object> detail = workflow.detail(id, 50L, null);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> steps = (List<Map<String, Object>>) detail.get("approvalSteps");
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> approvers =
        (List<Map<String, Object>>) steps.get(0).get("approvers");
    List<String> names = new ArrayList<>();
    for (Map<String, Object> approver : approvers)
      names.add(String.valueOf(approver.get("name")));
    assertTrue(names.contains("人员20"));
    assertTrue(names.contains("人员30"));
  }

  @Test
  void noLeaderSkipsApprovalAndNotifiesManagers() {
    configureApproval(true);
    String id = create(9120, 10L, false);
    assertEquals(
        "NONE",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
    assertEquals(1L, countNotice(50L, DemandNotices.NEW_DEMAND));
    assertEquals(0L, countNotice(20L, DemandNotices.APPROVAL));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_message WHERE demand_id=? AND kind='EVENT' AND content LIKE '%未配置部门主管%'",
            id));
  }

  @Test
  void selfOrInactiveLeaderSkipsApproval() {
    setupLeader(10L, "D1", 10L);
    configureApproval(true);
    assertEquals(
        "NONE",
        store
            .one("SELECT approval_status FROM rm_demand WHERE id=?", create(9130, 10L, false))
            .get("approvalStatus"));
    jdbc.update("UPDATE rm_demand_dept SET leader_id=20 WHERE dept_key='D1'");
    jdbc.update("DELETE FROM rm_demand_dept_leader WHERE dept_key='D1'");
    jdbc.update("INSERT INTO rm_demand_dept_leader(dept_key,user_id,sort_no) VALUES('D1',20,0)");
    jdbc.update("UPDATE ac_user SET deleted=TRUE WHERE id=20");
    assertEquals(
        "NONE",
        store
            .one("SELECT approval_status FROM rm_demand WHERE id=?", create(9131, 10L, false))
            .get("approvalStatus"));
  }

  @Test
  void leaderSubmitterSkipsOwnDepartmentLevelInDirectMode() {
    setupLeader(10L, "D1", 10L);
    addLeader("D1", 20L, 1);
    configureApprovalMode("DIRECT");
    String id = create(9700, 10L, false);
    Map<String, Object> row =
        store.one(
            "SELECT approval_status,approval_mode,approval_leader_id,approval_step FROM rm_demand WHERE id=?",
            id);
    assertEquals("NONE", row.get("approvalStatus"));
    assertEquals("NONE", row.get("approvalMode"));
    assertNull(row.get("approvalLeaderId"));
    assertEquals(0L, number(row.get("approvalStep")));
    assertEquals(
        0L, store.count("SELECT COUNT(*) FROM rm_demand_approval_step WHERE demand_id=?", id));
    assertEquals(
        0L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_approval_approver WHERE step_id IN (SELECT id FROM rm_demand_approval_step WHERE demand_id=?)",
            id));
    assertEquals(0L, countNotice(20L, DemandNotices.APPROVAL));
    assertEquals(1L, countNotice(50L, DemandNotices.NEW_DEMAND));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_message WHERE demand_id=? AND kind='EVENT' AND content='部门主管提交，自动跳过部门主管审批'",
            id));
    Map<String, Object> detail = workflow.detail(id, 50L, null);
    assertEquals("NONE", detail.get("approvalStatus"));
    assertTrue(((List<?>) detail.get("approvalSteps")).isEmpty());
  }

  @Test
  void hierarchySkipsSubmitterLeaderLevelAndContinuesToParent() {
    setupLeader(10L, "D2", 10L);
    addLeader("D2", 30L, 1);
    addLeader("D1", 20L, 0);
    configureApprovalMode("HIERARCHY");
    String id = create(9701, 10L, false);
    Map<String, Object> row =
        store.one(
            "SELECT approval_status,approval_step,approval_leader_id FROM rm_demand WHERE id=?",
            id);
    assertEquals("PENDING", row.get("approvalStatus"));
    assertEquals(1L, number(row.get("approvalStep")));
    assertEquals(20L, number(row.get("approvalLeaderId")));
    List<Map<String, Object>> steps =
        store.rows(
            "SELECT step_no,dept_key,dept_name,status FROM rm_demand_approval_step WHERE demand_id=? ORDER BY step_no",
            id);
    assertEquals(1, steps.size());
    assertEquals("D1", steps.get(0).get("deptKey"));
    assertEquals("PENDING", steps.get(0).get("status"));
    assertEquals(0L, countNotice(30L, DemandNotices.APPROVAL));
    assertEquals(1L, countNotice(20L, DemandNotices.APPROVAL));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_message WHERE demand_id=? AND kind='EVENT' AND content LIKE '部门主管提交，自动跳过本人主管部门：%'",
            id));
    approval.decide(
        id, body("decision", "APPROVE", "comment", "同意", "revision", revision(id)), 20L);
    assertEquals(
        "APPROVED",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
  }

  @Test
  void legacyLeaderIdSubmitterSkipsOwnDepartmentLevel() {
    setupLeader(10L, "D1", 20L);
    jdbc.update("UPDATE rm_demand_dept SET leader_id=10 WHERE dept_key='D1'");
    configureApprovalMode("DIRECT");
    String id = create(9702, 10L, false);
    assertEquals(
        "NONE",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
    assertEquals(0L, countNotice(20L, DemandNotices.APPROVAL));
  }

  @Test
  void leaderSubmitterFallsThroughToOtherDepartmentInDirectMode() {
    setupLeader(10L, "D1", 10L);
    addLeader("D1", 20L, 1);
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(?,?)", 10L, "D3");
    addLeader("D3", 60L, 0);
    configureApprovalMode("DIRECT");
    String id = create(9703, 10L, false);
    Map<String, Object> row =
        store.one("SELECT approval_status,approval_leader_id FROM rm_demand WHERE id=?", id);
    assertEquals("PENDING", row.get("approvalStatus"));
    assertEquals(60L, number(row.get("approvalLeaderId")));
    List<Map<String, Object>> steps =
        store.rows("SELECT step_no,dept_key,status FROM rm_demand_approval_step WHERE demand_id=?", id);
    assertEquals(1, steps.size());
    assertEquals("D3", steps.get(0).get("deptKey"));
    assertEquals(0L, countNotice(20L, DemandNotices.APPROVAL));
    assertEquals(1L, countNotice(60L, DemandNotices.APPROVAL));
  }

  @Test
  void leaderApprovalDisablesAnonymous() {
    Map<String, Object> form = store.one("SELECT revision FROM rm_demand_form WHERE form_key='A'");
    forms.configure(
        "A",
        body(
            "visibility",
            "LOGIN",
            "allowAnonymous",
            true,
            "published",
            true,
            "collectOnly",
            false,
            "revision",
            number(form.get("revision")),
            "roundMode",
            "NONE",
            "reminderMode",
            "DEFAULT",
            "requireMembers",
            false,
            "requiresLeaderApproval",
            true),
        1L);
    Map<String, Object> row =
        store.one(
            "SELECT allow_anonymous,requires_leader_approval FROM rm_demand_form WHERE form_key='A'");
    assertFalse(flag(row.get("allowAnonymous")));
    assertTrue(flag(row.get("requiresLeaderApproval")));
    BaseException error = assertThrows(BaseException.class, () -> create(9140, 10L, true));
    assertTrue(error.getMessage().contains("需部门主管审批"));
  }

  @Test
  void onlyCurrentLeaderCanApproveAndRevisionIsChecked() {
    setupLeader(10L, "D1", 20L);
    configureApproval(true);
    String id = create(9150, 10L, false);
    assertThrows(
        BaseException.class,
        () ->
            approval.decide(
                id, body("decision", "APPROVE", "revision", revision(id)), 30L));
    assertThrows(
        BaseException.class,
        () ->
            approval.decide(
                id, body("decision", "APPROVE", "revision", revision(id) - 1), 20L));
    approval.decide(id, body("decision", "APPROVE", "revision", revision(id)), 20L);
    assertThrows(
        BaseException.class,
        () ->
            approval.decide(
                id, body("decision", "APPROVE", "revision", revision(id)), 20L));
  }

  @Test
  void leaderCanViewPendingDetailButOthersCannot() {
    setupLeader(10L, "D1", 20L);
    configureApproval(true);
    String id = create(9160, 10L, false);
    Map<String, Object> leaderDetail = workflow.detail(id, 20L, null);
    assertEquals("PENDING", leaderDetail.get("approvalStatus"));
    assertEquals("人员20", leaderDetail.get("approvalLeaderName"));
    assertTrue(flag(leaderDetail.get("canApprove")));
    Map<String, Object> submitterDetail = workflow.detail(id, 10L, null);
    assertEquals("PENDING", submitterDetail.get("approvalStatus"));
    assertFalse(flag(submitterDetail.get("canFollowUp")));
    assertThrows(BaseException.class, () -> workflow.detail(id, 60L, null));
  }

  @Test
  void multipleLeadersAnyOneApproves() {
    setupLeader(10L, "D2", 20L);
    addLeader("D2", 30L, 1);
    configureApprovalMode("DIRECT");
    String id = create(9200, 10L, false);
    assertEquals(1L, countNotice(20L, DemandNotices.APPROVAL));
    assertEquals(1L, countNotice(30L, DemandNotices.APPROVAL));
    assertTrue(flag(workflow.detail(id, 30L, null).get("canApprove")));
    approval.decide(
        id, body("decision", "APPROVE", "comment", "同意", "revision", revision(id)), 20L);
    assertEquals(
        "APPROVED",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
    assertThrows(
        BaseException.class,
        () ->
            approval.decide(
                id, body("decision", "APPROVE", "revision", revision(id)), 30L));
    assertEquals(0L, number(access.capabilities(30L).get("approvalPending")));
    assertEquals(0L, notices.unread(30L));
    assertEquals(0, listScope(30L, "approval").size());
  }

  @Test
  void leaderAddedAfterSubmissionCanViewAndApprove() {
    setupLeader(10L, "D1", 20L);
    configureApproval(true);
    String id = create(9230, 10L, false);
    assertEquals(0, listScope(30L, "approval").size());
    assertEquals(0L, number(access.capabilities(30L).get("approvalPending")));
    addLeader("D1", 30L, 1);
    assertEquals(1, listScope(30L, "approval").size());
    assertEquals(1L, number(access.capabilities(30L).get("approvalPending")));
    Map<String, Object> detail = workflow.detail(id, 30L, null);
    assertEquals("PENDING", detail.get("approvalStatus"));
    assertTrue(flag(detail.get("canApprove")));
    List<?> approvers =
        (List<?>) listScope(30L, "approval").get(0).get("approvalApprovers");
    assertTrue(approvers.contains("人员20"));
    assertTrue(approvers.contains("人员30"));
    assertEquals(1, listScope(20L, "approval").size());
    assertEquals(1L, number(access.capabilities(20L).get("approvalPending")));
    approval.decide(
        id, body("decision", "APPROVE", "comment", "同意", "revision", revision(id)), 30L);
    assertEquals(
        "APPROVED",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
    assertEquals(0, listScope(20L, "approval").size());
    assertEquals(0, listScope(30L, "approval").size());
    assertEquals(0L, number(access.capabilities(30L).get("approvalPending")));
  }

  @Test
  void leaderAddedAfterSubmissionReceivesNextLevelTask() {
    setupLeader(10L, "D2", 30L);
    addLeader("D1", 60L, 0);
    configureApprovalMode("HIERARCHY");
    String id = create(9240, 10L, false);
    addLeader("D1", 20L, 1);
    assertEquals(0, listScope(20L, "approval").size());
    approval.decide(
        id, body("decision", "APPROVE", "comment", "组内同意", "revision", revision(id)), 30L);
    assertEquals(1, listScope(20L, "approval").size());
    assertEquals(1L, countNotice(20L, DemandNotices.APPROVAL));
    approval.decide(
        id, body("decision", "APPROVE", "comment", "部门同意", "revision", revision(id)), 20L);
    assertEquals(
        "APPROVED",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
  }

  @Test
  void submitterAddedAsLeaderCannotApproveOwnDemand() {
    setupLeader(10L, "D1", 20L);
    configureApproval(true);
    String id = create(9250, 10L, false);
    addLeader("D1", 10L, 1);
    assertEquals(0, listScope(10L, "approval").size());
    assertEquals(0L, number(access.capabilities(10L).get("approvalPending")));
    assertFalse(flag(workflow.detail(id, 10L, null).get("canApprove")));
  }

  @Test
  void leaderOfOtherDepartmentCannotSeePendingDemand() {
    setupLeader(10L, "D1", 20L);
    configureApproval(true);
    String id = create(9260, 10L, false);
    addLeader("D3", 60L, 0);
    assertEquals(0, listScope(60L, "approval").size());
    assertThrows(BaseException.class, () -> workflow.detail(id, 60L, null));
  }

  @Test
  void hierarchyApprovesLevelByLevelAndKeepsAggregatePending() {
    setupLeader(10L, "D2", 30L);
    addLeader("D1", 20L, 0);
    configureApprovalMode("HIERARCHY");
    String id = create(9210, 10L, false);
    Map<String, Object> demand =
        store.one("SELECT approval_status,approval_step FROM rm_demand WHERE id=?", id);
    assertEquals("PENDING", demand.get("approvalStatus"));
    assertEquals(1L, number(demand.get("approvalStep")));
    assertEquals(1L, countNotice(30L, DemandNotices.APPROVAL));
    assertEquals(0L, countNotice(20L, DemandNotices.APPROVAL));
    assertEquals(1, listScope(30L, "approval").size());
    assertTrue(listScope(50L, "pending").isEmpty());
    approval.decide(
        id, body("decision", "APPROVE", "comment", "组内同意", "revision", revision(id)), 30L);
    demand = store.one("SELECT approval_status,approval_step FROM rm_demand WHERE id=?", id);
    assertEquals("PENDING", demand.get("approvalStatus"));
    assertEquals(2L, number(demand.get("approvalStep")));
    assertEquals(1L, countNotice(20L, DemandNotices.APPROVAL));
    assertEquals(1, listScope(20L, "approval").size());
    assertTrue(listScope(50L, "pending").isEmpty());
    assertEquals(0L, countNotice(50L, DemandNotices.NEW_DEMAND));
    approval.decide(
        id, body("decision", "APPROVE", "comment", "部门同意", "revision", revision(id)), 20L);
    assertEquals(
        "APPROVED",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
    assertEquals(1L, countNotice(10L, DemandNotices.APPROVAL_RESULT));
    assertEquals(1L, countNotice(50L, DemandNotices.NEW_DEMAND));
    List<Map<String, Object>> steps = (List<Map<String, Object>>) workflow.detail(id, 10L, null).get("approvalSteps");
    assertEquals(2, steps.size());
    assertEquals("APPROVED", steps.get(0).get("status"));
    assertEquals("APPROVED", steps.get(1).get("status"));
    assertEquals("人员30", steps.get(0).get("actedByName"));
    assertEquals("组内同意", steps.get(0).get("comment"));
    assertEquals(1, ((List<?>) steps.get(0).get("approvers")).size());
  }

  @Test
  void involvedScopeKeepsApprovedAndRejectedDemands() {
    jdbc.update("INSERT INTO ac_user(id,name) VALUES(70,'人员70')");
    setupLeader(10L, "D1", 20L);
    configureApproval(true);
    String approved = create(9130, 10L, false);
    // 审批中：卡片待办与角标都计 1。
    assertEquals(1L, number(workflow.summary(20L, "involved").get(0).get("pending")));
    assertEquals(1L, number(access.capabilities(20L).get("approvalPending")));
    approval.decide(
        approved, body("decision", "APPROVE", "comment", "同意", "revision", revision(approved)), 20L);
    assertEquals(0, listScope(20L, "approval").size());
    List<Map<String, Object>> involved = listScope(20L, "involved");
    assertEquals(1, involved.size());
    assertEquals(approved, str(involved.get(0).get("id")));
    Map<String, Object> summary = workflow.summary(20L, "involved").get(0);
    assertEquals(1L, number(summary.get("total")));
    assertEquals(0L, number(summary.get("pending")));
    assertEquals(Boolean.FALSE, summary.get("canManage"));
    assertEquals(Boolean.FALSE, summary.get("canHandle"));

    String rejected = create(9131, 10L, false);
    approval.decide(
        rejected, body("decision", "REJECT", "comment", "信息不足", "revision", revision(rejected)), 20L);
    assertEquals(2, listScope(20L, "involved").size());
    assertEquals(1, listStatus(20L, "involved", "open").size());
    assertEquals(1, listStatus(20L, "involved", "closed").size());
    // 无经办、管理、审批关系的账户不可见，查看授权另行验证。
    assertTrue(listScope(70L, "involved").isEmpty());
    assertTrue(workflow.summary(70L, "involved").isEmpty());
  }

  @Test
  void involvedScopeUnionsHandledAndApproval() {
    setupLeader(10L, "D1", 20L);
    setupLeader(40L, "D2", 30L);
    configureApproval(true);
    String handled = create(9140, 10L, false);
    approval.decide(
        handled, body("decision", "APPROVE", "comment", "同意", "revision", revision(handled)), 20L);
    assignTo(handled, 30);
    String approved = create(9141, 40L, false);
    approval.decide(
        approved, body("decision", "APPROVE", "comment", "同意", "revision", revision(approved)), 30L);

    assertEquals(2, listScope(30L, "involved").size());
    Map<String, Object> summary = workflow.summary(30L, "involved").get(0);
    assertEquals(2L, number(summary.get("total")));
    // 只统计本人仍有待办的需求；已审批完成的不算待办。
    assertEquals(1L, number(summary.get("pending")));
    assertEquals(Boolean.TRUE, summary.get("canHandle"));
    assertEquals(1, listScope(20L, "involved").size());
  }

  @Test
  void involvedScopeKeepsIntermediateApprover() {
    setupLeader(10L, "D2", 30L);
    addLeader("D1", 20L, 0);
    configureApprovalMode("HIERARCHY");
    String id = create(9150, 10L, false);
    approval.decide(
        id, body("decision", "APPROVE", "comment", "组内同意", "revision", revision(id)), 30L);
    approval.decide(
        id, body("decision", "APPROVE", "comment", "部门同意", "revision", revision(id)), 20L);
    // 终审人为 20，中间级 30 通过 acted_by 保留在“全部”，且仍可打开详情。
    assertEquals("20", str(store.one("SELECT approval_leader_id FROM rm_demand WHERE id=?", id).get("approvalLeaderId")));
    assertEquals(1, listScope(30L, "involved").size());
    assertEquals(1, listScope(20L, "involved").size());
    assertEquals(id, str(workflow.demand(id, 30L, null, false).get("id")));
  }

  @Test
  void involvedScopeIncludesManagedFormAndIgnoresCreatorOnly() {
    String id = create(9170, 10L, false);
    // 50 只有 A 的管理授权：列表、汇总与详情同一口径。
    List<Map<String, Object>> rows = listScope(50L, "involved");
    assertEquals(1, rows.size());
    assertEquals(id, str(rows.get(0).get("id")));
    assertEquals(Boolean.TRUE, workflow.summary(50L, "involved").get(0).get("canManage"));
    assertEquals(id, str(workflow.demand(id, 50L, null, false).get("id")));
    // 收集单创建人没有管理授权时，不因创建身份进入 involved（详情也会拒绝）。
    jdbc.update("INSERT INTO ac_user(id,name) VALUES(70,'人员70')");
    jdbc.update(
        "INSERT INTO fm_user_form(form_key,name,description,status,is_deleted,is_folder,user_id) VALUES('E','自建单','测试',2,FALSE,FALSE,70)");
    jdbc.update(
        "INSERT INTO rm_demand_form(form_key,visibility,allow_anonymous,published) VALUES('E','LOGIN',TRUE,TRUE)");
    create("E", 9171, 10L, false);
    assertTrue(listScope(70L, "involved").isEmpty());
  }

  @Test
  void involvedScopeExcludesViewOnlyGrant() {
    jdbc.update("INSERT INTO ac_user(id,name) VALUES(70,'人员70')");
    String id = create(9160, 10L, false);
    jdbc.update("INSERT INTO rm_demand_acl(form_key,user_id,view_scope) VALUES('A',70,'ALL')");
    assertEquals(
        1L,
        workflow.list(70L, "managed", "all", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertTrue(listScope(70L, "involved").isEmpty());
    assertTrue(workflow.summary(70L, "involved").isEmpty());
  }

  @Test
  void hierarchySkipsDepartmentWithoutLeader() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D2')");
    addLeader("D1", 20L, 0);
    configureApprovalMode("HIERARCHY");
    String id = create(9220, 10L, false);
    Map<String, Object> demand =
        store.one("SELECT approval_status,approval_step FROM rm_demand WHERE id=?", id);
    assertEquals("PENDING", demand.get("approvalStatus"));
    assertEquals(1L, number(demand.get("approvalStep")));
    assertEquals(1L, countNotice(20L, DemandNotices.APPROVAL));
    approval.decide(id, body("decision", "APPROVE", "revision", revision(id)), 20L);
    assertEquals(
        "APPROVED",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
  }

  @Test
  void hierarchyRejectAtSecondLevelCancelsRemaining() {
    setupLeader(10L, "D2", 30L);
    addLeader("D1", 20L, 0);
    configureApprovalMode("HIERARCHY");
    String id = create(9230, 10L, false);
    approval.decide(
        id, body("decision", "APPROVE", "revision", revision(id)), 30L);
    approval.decide(
        id,
        body("decision", "REJECT", "comment", "部门驳回", "revision", revision(id)),
        20L);
    assertEquals(
        "REJECTED",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
    assertEquals(1L, countNotice(10L, DemandNotices.APPROVAL_RESULT));
    assertEquals(0L, countNotice(50L, DemandNotices.NEW_DEMAND));
    List<Map<String, Object>> steps =
        (List<Map<String, Object>>) workflow.detail(id, 10L, null).get("approvalSteps");
    assertEquals("APPROVED", steps.get(0).get("status"));
    assertEquals("REJECTED", steps.get(1).get("status"));
  }

  @Test
  void selfLeaderLevelIsSkippedToParent() {
    setupLeader(10L, "D2", 10L);
    addLeader("D1", 20L, 0);
    configureApprovalMode("HIERARCHY");
    String id = create(9240, 10L, false);
    assertEquals(0L, countNotice(10L, DemandNotices.APPROVAL));
    assertEquals(1L, countNotice(20L, DemandNotices.APPROVAL));
    approval.decide(id, body("decision", "APPROVE", "revision", revision(id)), 20L);
    assertEquals(
        "APPROVED",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
  }

  @Test
  void directModeDoesNotClimbToParent() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D2')");
    addLeader("D1", 20L, 0);
    configureApprovalMode("DIRECT");
    String id = create(9250, 10L, false);
    assertEquals(
        "NONE",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
    assertEquals(0L, countNotice(20L, DemandNotices.APPROVAL));
    assertEquals(1L, countNotice(50L, DemandNotices.NEW_DEMAND));
  }

  @Test
  void multipleDepartmentsPickFirstWithLeader() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D2'),(10,'D3')");
    addLeader("D3", 30L, 0);
    configureApprovalMode("DIRECT");
    String id = create(9260, 10L, false);
    assertEquals(
        "PENDING",
        store.one("SELECT approval_status FROM rm_demand WHERE id=?", id).get("approvalStatus"));
    assertEquals(1L, countNotice(30L, DemandNotices.APPROVAL));
    approval.decide(id, body("decision", "APPROVE", "revision", revision(id)), 30L);
  }

  @Test
  void columnConfigDropsUnknownKeysAndPersists() {
    grant(60, DemandPermissions.FORM_MANAGE);
    FormFieldVO field = new FormFieldVO("score", "评分", "INPUT");
    when(fields.listFormFields("A")).thenReturn(new ArrayList<>(Collections.singletonList(field)));
    forms.saveColumnConfig(
        "A", body("columns", Arrays.asList("title", "score", "hacker", "score")), 50L);
    Map<String, Object> info = forms.columnConfigInfo("A", 50L);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> columns = (List<Map<String, Object>>) info.get("columnConfig");
    assertEquals(Arrays.asList("title", "score"), columns.stream().map(c -> c.get("key")).collect(java.util.stream.Collectors.toList()));
    assertEquals(1, ((List<?>) info.get("fieldOptions")).size());
    assertThrows(BaseException.class, () -> forms.saveColumnConfig("A", body("columns", "title"), 30L));
  }

  @Test
  void columnConfigCustomLabelsPersistWithLegacyCompatibility() {
    FormFieldVO score = new FormFieldVO("score", "评分", "INPUT");
    FormFieldVO remark = new FormFieldVO("remark", "备注", "INPUT");
    when(fields.listFormFields("A")).thenReturn(new ArrayList<>(Arrays.asList(score, remark)));
    Map<String, Object> labels = new LinkedHashMap<>();
    labels.put("title", " 改善事项 ");
    labels.put("score", "  得分 ");
    labels.put("remark", "   ");
    labels.put("decision", "采纳结果");
    labels.put("hacker", "越权名称");
    forms.saveColumnConfig(
        "A",
        body(
            "columns", Arrays.asList("score", "title", "remark", "hacker", "score"),
            "labels", labels),
        50L);
    List<Map<String, Object>> columns =
        (List<Map<String, Object>>) forms.columnConfigInfo("A", 50L).get("columnConfig");
    assertEquals(Arrays.asList("title", "score", "remark"), columnKeys(columns));
    Map<String, Map<String, Object>> byKey = columnsByKey(columns);
    assertEquals("改善事项", byKey.get("title").get("label"));
    assertEquals("需求", byKey.get("title").get("defaultLabel"));
    assertEquals("得分", byKey.get("score").get("label"));
    assertEquals("评分", byKey.get("score").get("defaultLabel"));
    assertEquals("备注", byKey.get("remark").get("label"));
    assertEquals("备注", byKey.get("remark").get("defaultLabel"));
    String stored =
        jdbc.queryForObject(
            "SELECT column_config FROM rm_demand_form WHERE form_key='A'", String.class);
    assertTrue(stored.contains("\"title\":\"改善事项\""));
    assertTrue(stored.contains("\"score\":\"得分\""));
    assertFalse(stored.contains("越权名称"));
    assertFalse(stored.contains("\"decision\""));
    // 自定义名称保持，未自定义字段随题目 label 更新。
    when(fields.listFormFields("A"))
        .thenReturn(
            new ArrayList<>(
                Arrays.asList(
                    new FormFieldVO("score", "评分项", "INPUT"),
                    new FormFieldVO("remark", "备注项", "INPUT"))));
    columns = (List<Map<String, Object>>) forms.columnConfigInfo("A", 50L).get("columnConfig");
    byKey = columnsByKey(columns);
    assertEquals("得分", byKey.get("score").get("label"));
    assertEquals("评分项", byKey.get("score").get("defaultLabel"));
    assertEquals("备注项", byKey.get("remark").get("label"));
    assertEquals("备注项", byKey.get("remark").get("defaultLabel"));
    // 超过 20 个字拒绝保存。
    final Map<String, Object> longLabels = new LinkedHashMap<>();
    longLabels.put("score", "一二三四五六七八九十一二三四五六七八九十一");
    assertThrows(
        BaseException.class,
        () ->
            forms.saveColumnConfig(
                "A",
                body("columns", Arrays.asList("title", "score"), "labels", longLabels),
                50L));
    // 旧版 key 数组仍可读取，title 始终固定首列。
    jdbc.update(
        "UPDATE rm_demand_form SET column_config=? WHERE form_key='A'",
        "[\"score\",\"title\"]");
    columns = (List<Map<String, Object>>) forms.columnConfigInfo("A", 50L).get("columnConfig");
    assertEquals(Arrays.asList("title", "score"), columnKeys(columns));
    assertEquals("需求", columns.get(0).get("label"));
    assertEquals("评分项", columns.get(1).get("label"));
    // 旧版仅提交 columns 的请求兼容，并按固定首列规范顺序。
    forms.saveColumnConfig("A", body("columns", Arrays.asList("score", "title")), 50L);
    columns = (List<Map<String, Object>>) forms.columnConfigInfo("A", 50L).get("columnConfig");
    assertEquals(Arrays.asList("title", "score"), columnKeys(columns));
    assertEquals("需求", columns.get(0).get("label"));
    // 收集配置保存同时兼容新对象格式。
    Long currentRevision =
        jdbc.queryForObject("SELECT revision FROM rm_demand_form WHERE form_key='A'", Long.class);
    forms.configure(
        "A",
        body(
            "revision", currentRevision,
            "visibility", "LOGIN",
            "allowAnonymous", false,
            "published", true,
            "columnConfig",
            body(
                "columns", Arrays.asList("title", "score"),
                "labels", body("score", "配置得分"))),
        1L);
    columns = (List<Map<String, Object>>) forms.columnConfigInfo("A", 50L).get("columnConfig");
    assertEquals("配置得分", columns.get(1).get("label"));
    assertEquals("评分项", columns.get(1).get("defaultLabel"));
  }

  private static List<Object> columnKeys(List<Map<String, Object>> columns) {
    List<Object> keys = new ArrayList<>();
    for (Map<String, Object> column : columns) keys.add(column.get("key"));
    return keys;
  }

  private static Map<String, Map<String, Object>> columnsByKey(List<Map<String, Object>> columns) {
    Map<String, Map<String, Object>> result = new LinkedHashMap<>();
    for (Map<String, Object> column : columns)
      result.put(String.valueOf(column.get("key")), column);
    return result;
  }

  @Test
  void listStatusFilterAndColumnValuesFollowDemandState() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D1')");
    String openId = create(9300, 10L, false);
    jdbc.update(
        "UPDATE fm_user_form_data SET original_data=? WHERE id=?",
        "{\"title\":\"改进建议\",\"score\":\"90\"}",
        9300);
    FormFieldVO field = new FormFieldVO("score", "评分", "INPUT");
    when(fields.listFormFields("A")).thenReturn(new ArrayList<>(Collections.singletonList(field)));
    forms.saveColumnConfig(
        "A", body("columns", Arrays.asList("title", "department", "score")), 50L);

    @SuppressWarnings("unchecked")
    List<Map<String, Object>> openRows =
        (List<Map<String, Object>>)
            workflow.list(50L, "managed", "open", "", "", "", "", "", "", "", 1, 20).get("rows");
    assertEquals(1, openRows.size());
    assertEquals("总部 / 技术部", openRows.get(0).get("departmentText"));
    assertEquals("90", ((Map<?, ?>) openRows.get(0).get("fieldValues")).get("score"));
    assertEquals(
        0L, workflow.list(50L, "managed", "closed", "", "", "", "", "", "", "", 1, 20).get("total"));

    jdbc.update("UPDATE rm_demand SET progress='COMPLETED' WHERE id=?", openId);
    assertEquals(
        0L, workflow.list(50L, "managed", "open", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(
        1L, workflow.list(50L, "managed", "closed", "", "", "", "", "", "", "", 1, 20).get("total"));

    String rejectedId = create(9301, 10L, false);
    jdbc.update("UPDATE rm_demand SET decision='REJECTED' WHERE id=?", rejectedId);
    assertEquals(
        2L, workflow.list(50L, "managed", "closed", "", "", "", "", "", "", "", 1, 20).get("total"));

    @SuppressWarnings("unchecked")
    List<Map<String, Object>> exportRows =
        (List<Map<String, Object>>)
            workflow
                .exportRows(50L, "managed", "all", "", "", "", "", "", "", "", 200)
                .get("rows");
    assertEquals(2, exportRows.size());
    assertFalse(exportRows.get(0).containsKey("fieldValues"));
  }

  @Test
  void tableScopeRequiresOwnerOrManager() throws Exception {
    String id = create(9400, 10L, false);
    assignTo(id, 30);
    // 经办人只保留待办，不再拥有整单总表。
    assertEquals(0L, workflow.list(30L, "table", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertTrue(workflow.summary(30L, "table").isEmpty());
    assertEquals(0, rowCount(export.requests(30L, "table", "", "", "", "", "", "", "")));
    assertEquals(
        1L, workflow.list(30L, "pending", "", "", "", "", "", "", "", 1, 20).get("total"));
    // 单据管理员与创建人仍可查看总表。
    assertEquals(1L, workflow.list(50L, "table", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(1, workflow.summary(50L, "table").size());
    assertEquals(1, rowCount(export.requests(50L, "table", "", "", "", "", "", "", "")));
    assertEquals(1L, workflow.list(1L, "table", "", "", "", "", "", "", "", 1, 20).get("total"));
    // 经办人详情仍可打开已授权收集单的需求，不影响处理。
    assertEquals(id, workflow.detail(id, 30L, null).get("id"));
  }

  @Test
  void handledScopeIncludesCompletedAssigned() throws Exception {
    String open = create(9500, 10L, false);
    assignTo(open, 30);
    String done = create(9501, 10L, false);
    assignTo(done, 30);
    outcome(done, "ACCEPTED", "COMPLETED", "采纳", "完成实施");
    String other = create(9502, 10L, false);
    assignTo(other, 40);
    create(9503, 10L, false);

    assertEquals(2L, listHandled(30L, "all").get("total"));
    assertEquals(1L, listHandled(30L, "open").get("total"));
    assertEquals(1L, listHandled(30L, "closed").get("total"));
    Map<String, Object> summary = workflow.summary(30L, "handled").get(0);
    assertEquals(2L, ((Number) summary.get("total")).longValue());
    assertEquals(1L, ((Number) summary.get("pending")).longValue());
    assertEquals(2, rowCount(exportHandled(30L, "all")));
    assertEquals(0L, workflow.list(30L, "table", "", "", "", "", "", "", "", 1, 20).get("total"));
    assertEquals(1L, listHandled(40L, "all").get("total"));
    assertEquals(done, workflow.detail(done, 30L, null).get("id"));
  }

  @Test
  void assignStoresDeadlineAndComputesDueStatus() throws Exception {
    String id = create(9600, 10L, false);
    Timestamp due = Timestamp.valueOf(LocalDateTime.now().plusHours(48).withNano(0));
    workflow.assign(id, 30L, due.toString(), revision(id), 1L);
    Map<String, Object> row =
        store.one(
            "SELECT handler_id,due_at,due_warn_at,due_set_by,extension_status FROM rm_demand WHERE id=?",
            id);
    assertEquals(30L, number(row.get("handlerId")));
    assertEquals(due.getTime() / 1000, ((Timestamp) row.get("dueAt")).getTime() / 1000);
    assertEquals(due.getTime() - 24 * 3600_000L, ((Timestamp) row.get("dueWarnAt")).getTime());
    assertEquals(1L, number(row.get("dueSetBy")));
    assertEquals("NORMAL", workflow.detail(id, 30L, null).get("dueStatus"));

    Timestamp past = Timestamp.valueOf(LocalDateTime.now().minusHours(1).withNano(0));
    assertThrows(
        BaseException.class,
        () -> workflow.assign(id, 30L, past.toString(), revision(id), 1L));

    jdbc.update(
        "UPDATE rm_demand SET due_at=?,due_warn_at=? WHERE id=?",
        past,
        new Timestamp(past.getTime() - 24 * 3600_000L),
        id);
    assertEquals("OVERDUE", workflow.detail(id, 30L, null).get("dueStatus"));
    Timestamp soon = Timestamp.valueOf(LocalDateTime.now().plusHours(2).withNano(0));
    jdbc.update("UPDATE rm_demand SET due_at=?,due_warn_at=? WHERE id=?", soon, past, id);
    assertEquals("DUE_SOON", workflow.detail(id, 30L, null).get("dueStatus"));

    String normalId = create(9601, 10L, false);
    Timestamp later = Timestamp.valueOf(LocalDateTime.now().plusDays(3).withNano(0));
    workflow.assign(normalId, 30L, later.toString(), revision(normalId), 1L);
    assertEquals(1L, listDue(30L, "handled", "DUE_SOON").get("total"));
    assertEquals(1L, listDue(30L, "handled", "NORMAL").get("total"));
    jdbc.update("UPDATE rm_demand SET due_at=?,due_warn_at=? WHERE id=?", past, past, id);
    assertEquals(1L, listDue(30L, "handled", "OVERDUE").get("total"));
    assertEquals(0L, listDue(30L, "handled", "DUE_SOON").get("total"));

    // 发布明确采纳结果后停止计超期。
    outcome(id, "DEFERRED", "NONE", "暂缓", "");
    assertEquals("NONE", workflow.detail(id, 30L, null).get("dueStatus"));
    assertEquals(0L, listDue(30L, "handled", "OVERDUE").get("total"));

    workflow.assign(normalId, null, null, revision(normalId), 1L);
    assertNull(store.one("SELECT due_at FROM rm_demand WHERE id=?", normalId).get("dueAt"));
  }

  @Test
  void assignRejectsEmptyWhenNoHandlerAndKeepsCancelForAssigned() throws Exception {
    String id = create(9602, 10L, false);
    BaseException empty =
        assertThrows(
            BaseException.class, () -> workflow.assign(id, null, null, revision(id), 1L));
    assertEquals(409, empty.getCode());
    assertTrue(empty.getMessage().contains("请选择经办人"));
    assertNull(store.one("SELECT handler_id FROM rm_demand WHERE id=?", id).get("handlerId"));
    assertEquals(
        0L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_message WHERE demand_id=? AND kind='AUDIT'"
                + " AND content='取消经办分派'",
            id));
    workflow.assign(id, 30L, null, revision(id), 1L);
    workflow.assign(id, null, null, revision(id), 1L);
    assertNull(store.one("SELECT handler_id FROM rm_demand WHERE id=?", id).get("handlerId"));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_message WHERE demand_id=? AND kind='AUDIT'"
                + " AND content='取消经办分派'",
            id));
  }

  @Test
  void deadlineJobSendsDueAndOverdueOncePerDay() throws Exception {
    String id = create(9610, 10L, false);
    Timestamp due = Timestamp.valueOf(LocalDateTime.now().plusHours(2).withNano(0));
    workflow.assign(id, 30L, due.toString(), revision(id), 1L);
    LocalDateTime now = LocalDateTime.now();
    assertEquals(1, deadlineJob.run(now));
    assertEquals(0, deadlineJob.run(now));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=30 AND kind='HANDLER_DUE' AND demand_id=?",
            id));
    assertEquals(
        0L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=40 AND kind='HANDLER_DUE' AND demand_id=?",
            id));

    Timestamp past = Timestamp.valueOf(now.minusHours(1).withNano(0));
    jdbc.update("UPDATE rm_demand SET due_at=?,due_warn_at=? WHERE id=?", past, past, id);
    assertEquals(1, deadlineJob.run(now));
    assertEquals(0, deadlineJob.run(now));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=30 AND kind='HANDLER_OVERDUE' AND demand_id=?",
            id));

    outcome(id, "DEFERRED", "NONE", "暂缓", "");
    assertEquals(0, deadlineJob.run(now.plusDays(1)));

    String other = create(9611, 10L, false);
    Timestamp later = Timestamp.valueOf(now.plusDays(2).withNano(0));
    workflow.assign(other, 30L, later.toString(), revision(other), 1L);
    jdbc.update("UPDATE rm_demand_form SET handle_reminder_mode='NONE' WHERE form_key='A'");
    assertEquals(0, deadlineJob.run(now.plusDays(2).minusHours(1)));
  }

  @Test
  void urgeAllowsSubmitterOrManagerAndIsLimitedDaily() throws Exception {
    String id = create(9620, 10L, false);
    Map<String, Object> submitterDetail = workflow.detail(id, 10L, null);
    assertEquals(Boolean.TRUE, submitterDetail.get("canUrge"));
    assertEquals("MANAGER", submitterDetail.get("urgeTarget"));
    assertEquals(Boolean.FALSE, submitterDetail.get("urgedToday"));
    // 未分派时提交人可催办，提醒单据管理员。
    workflow.urge(id, "请尽快分派", 10L);
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=50 AND kind='SUBMITTER_URGE' AND demand_id=?",
            id));
    assertEquals(Boolean.TRUE, workflow.detail(id, 10L, null).get("urgedToday"));
    // 当日提交人再次催办、管理员催办均拒绝，整条需求当天共享一次。
    BaseException duplicate =
        assertThrows(BaseException.class, () -> workflow.urge(id, null, 10L));
    assertEquals(409, duplicate.getCode());
    BaseException unrelated =
        assertThrows(BaseException.class, () -> workflow.urge(id, null, 40L));
    assertEquals(403, unrelated.getCode());
    assignTo(id, 30);
    BaseException sameDay =
        assertThrows(BaseException.class, () -> workflow.urge(id, null, 50L));
    assertEquals(409, sameDay.getCode());
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_message WHERE demand_id=? AND kind='AUDIT' AND content LIKE '%催办%'",
            id));
    assertEquals(
        1,
        ((Number) store.one("SELECT urge_count FROM rm_demand WHERE id=?", id).get("urgeCount"))
            .intValue());
    // 次日管理员可催办经办人，提交人当日仍不可重复。
    Timestamp yesterday = Timestamp.valueOf(LocalDateTime.now().minusDays(1).withNano(0));
    jdbc.update("UPDATE rm_demand SET urged_at=? WHERE id=?", yesterday, id);
    workflow.urge(id, "请尽快处理", 50L);
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=30 AND kind='HANDLER_URGE' AND demand_id=?",
            id));
    assertEquals(
        2,
        ((Number) store.one("SELECT urge_count FROM rm_demand WHERE id=?", id).get("urgeCount"))
            .intValue());
    assertThrows(BaseException.class, () -> workflow.urge(id, null, 10L));
  }

  @Test
  void submitterUrgesApprovalPendingAssignedAndClosedStates() throws Exception {
    // 审批中：提交人可催办单据管理员。
    String pending = create(9625, 10L, false);
    jdbc.update("UPDATE rm_demand SET approval_status='PENDING' WHERE id=?", pending);
    Map<String, Object> pendingDetail = workflow.detail(pending, 10L, null);
    assertEquals(Boolean.TRUE, pendingDetail.get("canUrge"));
    assertEquals("MANAGER", pendingDetail.get("urgeTarget"));
    workflow.urge(pending, "请关注审批", 10L);
    Map<String, Object> pendingNotice =
        store.one(
            "SELECT content FROM rm_demand_notice WHERE user_id=50 AND kind='SUBMITTER_URGE' AND demand_id=?",
            pending);
    assertNotNull(pendingNotice);
    assertTrue(String.valueOf(pendingNotice.get("content")).contains("主管审批"));

    // 已分派待处理：提交人催办经办人。
    String assigned = create(9626, 10L, false);
    assignTo(assigned, 30);
    Map<String, Object> assignedDetail = workflow.detail(assigned, 10L, null);
    assertEquals("HANDLER", assignedDetail.get("urgeTarget"));
    workflow.urge(assigned, "请尽快处理", 10L);
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=30 AND kind='HANDLER_URGE' AND demand_id=?",
            assigned));

    // 采纳待实施、实施中、暂缓：办结前提交人均可催办经办人。
    String planned = create(9627, 10L, false);
    assignTo(planned, 30);
    outcome(planned, "ACCEPTED", "PLANNED", "采纳", "");
    assertEquals("HANDLER", workflow.detail(planned, 10L, null).get("urgeTarget"));
    workflow.urge(planned, null, 10L);
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=30 AND kind='HANDLER_URGE' AND demand_id=?",
            planned));
    String inProgress = create(9628, 10L, false);
    assignTo(inProgress, 30);
    outcome(inProgress, "ACCEPTED", "IN_PROGRESS", "实施", "");
    workflow.urge(inProgress, null, 10L);
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=30 AND kind='HANDLER_URGE' AND demand_id=?",
            inProgress));
    String deferred = create(9629, 10L, false);
    assignTo(deferred, 30);
    outcome(deferred, "DEFERRED", "NONE", "暂缓", "");
    workflow.urge(deferred, null, 10L);
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=30 AND kind='HANDLER_URGE' AND demand_id=?",
            deferred));

    // 已完成、不采纳、审批驳回：不可催办。
    String completed = create(9631, 10L, false);
    assignTo(completed, 30);
    outcome(completed, "ACCEPTED", "COMPLETED", "采纳", "完成");
    assertFalse(Boolean.TRUE.equals(workflow.detail(completed, 10L, null).get("canUrge")));
    assertThrows(BaseException.class, () -> workflow.urge(completed, null, 10L));
    String rejected = create(9632, 10L, false);
    jdbc.update("UPDATE rm_demand SET decision='REJECTED' WHERE id=?", rejected);
    assertFalse(Boolean.TRUE.equals(workflow.detail(rejected, 10L, null).get("canUrge")));
    assertThrows(BaseException.class, () -> workflow.urge(rejected, null, 10L));
    String approvalRejected = create(9633, 10L, false);
    jdbc.update("UPDATE rm_demand SET approval_status='REJECTED' WHERE id=?", approvalRejected);
    assertFalse(
        Boolean.TRUE.equals(workflow.detail(approvalRejected, 10L, null).get("canUrge")));
    assertThrows(BaseException.class, () -> workflow.urge(approvalRejected, null, 10L));
  }

  @Test
  void submitterUrgesUnusableHandlerNotifiesManagers() throws Exception {
    String id = create(9634, 10L, false);
    assignTo(id, 30);
    jdbc.update("UPDATE ac_user SET deleted=TRUE WHERE id=30");
    Map<String, Object> detail = workflow.detail(id, 10L, null);
    assertEquals(Boolean.TRUE, detail.get("canUrge"));
    assertEquals("MANAGER", detail.get("urgeTarget"));
    workflow.urge(id, null, 10L);
    Map<String, Object> notice =
        store.one(
            "SELECT content FROM rm_demand_notice WHERE user_id=50 AND kind='SUBMITTER_URGE' AND demand_id=?",
            id);
    assertNotNull(notice);
    assertTrue(String.valueOf(notice.get("content")).contains("经办人暂不可用"));
    assertEquals(
        0L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=30 AND kind='HANDLER_URGE' AND demand_id=?",
            id));
  }

  @Test
  void extensionFlowRequiresHandlerAndManagerDecision() throws Exception {
    String id = create(9630, 10L, false);
    Timestamp due = Timestamp.valueOf(LocalDateTime.now().plusDays(2).withNano(0));
    workflow.assign(id, 30L, due.toString(), revision(id), 1L);
    Timestamp next = Timestamp.valueOf(LocalDateTime.now().plusDays(5).withNano(0));
    assertThrows(
        BaseException.class,
        () -> workflow.applyExtension(id, next.toString(), "需要协调外部供应商", 40L));
    workflow.applyExtension(id, next.toString(), "需要协调外部供应商", 30L);
    Map<String, Object> row =
        store.one(
            "SELECT extension_status,extension_due_at,extension_reason FROM rm_demand WHERE id=?",
            id);
    assertEquals("PENDING", row.get("extensionStatus"));
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=50 AND kind='EXTENSION' AND demand_id=?",
            id));
    assertTrue(Boolean.TRUE.equals(workflow.detail(id, 50L, null).get("canDecideExtension")));
    assertThrows(
        BaseException.class,
        () -> workflow.applyExtension(id, next.toString(), "再次申请", 30L));
    assertThrows(
        BaseException.class,
        () -> workflow.decideExtension(id, true, "", revision(id), 30L));

    workflow.decideExtension(id, true, "同意", revision(id), 50L);
    row = store.one("SELECT extension_status,due_at FROM rm_demand WHERE id=?", id);
    assertEquals("APPROVED", row.get("extensionStatus"));
    assertEquals(next.getTime() / 1000, ((Timestamp) row.get("dueAt")).getTime() / 1000);
    assertEquals(
        1L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=30 AND kind='EXTENSION_RESULT' AND demand_id=?",
            id));

    Timestamp next2 = Timestamp.valueOf(LocalDateTime.now().plusDays(8).withNano(0));
    workflow.applyExtension(id, next2.toString(), "再延期", 30L);
    workflow.decideExtension(id, false, "项目已排期", revision(id), 50L);
    row = store.one("SELECT extension_status,due_at FROM rm_demand WHERE id=?", id);
    assertEquals("REJECTED", row.get("extensionStatus"));
    assertEquals(next.getTime() / 1000, ((Timestamp) row.get("dueAt")).getTime() / 1000);
  }

  @Test
  void outcomeClosesPendingExtensionAndDecisionChecksRevision() throws Exception {
    String id = create(9635, 10L, false);
    Timestamp due = Timestamp.valueOf(LocalDateTime.now().plusDays(2).withNano(0));
    workflow.assign(id, 30L, due.toString(), revision(id), 1L);
    Timestamp next = Timestamp.valueOf(LocalDateTime.now().plusDays(5).withNano(0));
    workflow.applyExtension(id, next.toString(), "需要协调外部供应商", 30L);
    assertEquals("PENDING", store.one("SELECT extension_status FROM rm_demand WHERE id=?", id).get("extensionStatus"));

    long stale = revision(id);
    outcome(id, "DEFERRED", "NONE", "暂缓", "");
    assertEquals("NONE", store.one("SELECT extension_status FROM rm_demand WHERE id=?", id).get("extensionStatus"));
    assertThrows(
        BaseException.class, () -> workflow.decideExtension(id, true, "", stale, 50L));
    assertEquals(
        0L,
        store.count(
            "SELECT COUNT(*) FROM rm_demand_notice WHERE user_id=30 AND kind='EXTENSION_RESULT' AND demand_id=?",
            id));
  }

  @Test
  void extensionDecisionRejectsStaleRevision() throws Exception {
    String id = create(9636, 10L, false);
    Timestamp due = Timestamp.valueOf(LocalDateTime.now().plusDays(2).withNano(0));
    workflow.assign(id, 30L, due.toString(), revision(id), 1L);
    Timestamp next = Timestamp.valueOf(LocalDateTime.now().plusDays(5).withNano(0));
    workflow.applyExtension(id, next.toString(), "需要协调外部供应商", 30L);
    long stale = revision(id);
    // 模拟并发改动导致的版本推进，审批页仍停留在旧版本。
    jdbc.update("UPDATE rm_demand SET revision=revision+1 WHERE id=?", id);
    assertThrows(
        BaseException.class, () -> workflow.decideExtension(id, true, "", stale, 50L));
    workflow.decideExtension(id, true, "同意", revision(id), 50L);
    assertEquals("APPROVED", store.one("SELECT extension_status FROM rm_demand WHERE id=?", id).get("extensionStatus"));
  }

  @Test
  void deadlineHiddenFromSubmitter() throws Exception {
    String id = create(9640, 10L, false);
    Timestamp due = Timestamp.valueOf(LocalDateTime.now().plusDays(3).withNano(0));
    workflow.assign(id, 30L, due.toString(), revision(id), 1L);
    Map<String, Object> detail = workflow.detail(id, 10L, null);
    assertFalse(detail.containsKey("dueAt"));
    assertFalse(detail.containsKey("dueStatus"));
    assertFalse(detail.containsKey("extension"));
    assertFalse(detail.containsKey("handlerId"));
    assertFalse(detail.containsKey("urgeCount"));
    assertFalse(detail.containsKey("urgedAt"));
    assertEquals(Boolean.TRUE, detail.get("canUrge"));
    assertEquals("HANDLER", detail.get("urgeTarget"));
    assertEquals(Boolean.FALSE, detail.get("urgedToday"));
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> rows =
        (List<Map<String, Object>>)
            workflow.list(10L, "mine", "all", "", "", "", "", "", "", "", 1, 20).get("rows");
    assertFalse(rows.get(0).containsKey("dueAt"));
    assertFalse(rows.get(0).containsKey("dueStatus"));
    assertFalse(rows.get(0).containsKey("urgeCount"));
    assertFalse(rows.get(0).containsKey("urgedAt"));
    assertFalse(rows.get(0).containsKey("submitterId"));
    assertEquals(Boolean.TRUE, rows.get(0).get("canUrge"));
    assertEquals("HANDLER", rows.get(0).get("urgeTarget"));
    assertEquals(Boolean.FALSE, rows.get(0).get("urgedToday"));
    // 非 staff 无法通过时限筛选探测状态：筛选被忽略，行数不随时限条件变化。
    assertEquals(1L, listDue(10L, "mine", "OVERDUE").get("total"));
    assertEquals(1L, listDue(10L, "mine", "NONE").get("total"));
    Map<String, Object> staff = workflow.detail(id, 30L, null);
    assertTrue(staff.containsKey("dueAt"));
    assertEquals("NORMAL", staff.get("dueStatus"));
    // 默认处理天数只随汇总下发给经办/管理侧，供批量分派预填。
    jdbc.update("UPDATE rm_demand_form SET handle_days=3 WHERE form_key='A'");
    assertEquals(
        3, ((Number) workflow.summary(30L, "involved").get(0).get("handleDays")).intValue());
    assertFalse(workflow.summary(10L, "mine").get(0).containsKey("handleDays"));
  }

  @Test
  void overviewUsesReadableContentInsteadOfFirstAnswer() {
    List<FormFieldVO> fields = new ArrayList<>();
    fields.add(new FormFieldVO("dept", "填报人部门", "DEPT_SELECT"));
    fields.add(new FormFieldVO("title", "需求标题", "INPUT"));
    fields.add(
        new FormFieldVO("f1label", "总体而言，您目前在公司的工作体验满意度如何？", "RADIO"));
    fields.add(
        new FormFieldVO("f2label", "您最希望公司在以下哪个方面优先改善？", "CHECKBOX"));
    fields.add(new FormFieldVO("f3", "补充说明", "TEXTAREA"));
    fields.add(new FormFieldVO("file", "附件", "UPLOAD"));
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("dept", Collections.singletonList("技术部"));
    data.put("title", "设备维护");
    data.put("f1label", "一般");
    data.put("f2label", Arrays.asList("薪酬福利", "培训"));
    data.put("f3", "希望增加设备编号查询维护历史，减少重复查找。");
    data.put("file", Collections.singletonList(Collections.singletonMap("name", "方案.pdf")));
    assertEquals("希望增加设备编号查询维护历史，减少重复查找。", formFields.overview(fields, data));

    data.remove("f3");
    String choiceOnly = formFields.overview(fields, data);
    assertTrue(choiceOnly.contains("一般"));
    assertTrue(choiceOnly.contains("薪酬福利"));
    assertTrue(choiceOnly.contains("；"));
    assertFalse(choiceOnly.startsWith("一般"));

    Map<String, Object> noise = new LinkedHashMap<>();
    noise.put("dept", Collections.singletonList("技术部"));
    noise.put("title", "一般");
    noise.put("file", Collections.singletonList(Collections.singletonMap("name", "方案.pdf")));
    assertEquals("", formFields.overview(fields, noise));
  }

  @Test
  void listSupportsColumnFiltersAndExportsConsistently() throws Exception {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D1')");
    String d1 = create(300, 10L, false);
    assignTo(d1, 30);
    outcome(d1, "ACCEPTED", "IN_PROGRESS", "采纳说明", "");
    workflow.reply(d1, "REPLY", "正式回复", 30L);
    String d2 = create(301, 20L, false);
    assignTo(d2, 40);
    outcomeBy(d2, 40L, "REJECTED", "NONE", "不采纳", "");
    String requestNo =
        String.valueOf(store.one("SELECT request_no FROM rm_demand WHERE id=?", d1).get("requestNo"));
    String empty = "";
    String today = LocalDate.now().toString();

    assertEquals(1L, number(listFiltered(50L, "table", "", sf("submitter", "人员10")).get("total")));
    assertEquals(0L, number(listFiltered(50L, "table", "", sf("submitter", "人员30")).get("total")));
    assertEquals(1L, number(listFiltered(50L, "table", "", sf("handler", "人员40")).get("total")));
    assertEquals(1L, number(listFiltered(50L, "table", "", sf("handler", "人员30")).get("total")));
    assertEquals(1L, number(listFiltered(50L, "table", "", sf("requestNo", requestNo)).get("total")));
    assertEquals(0L, number(listFiltered(50L, "table", "", sf("requestNo", "NOPE-NO")).get("total")));
    assertEquals(1L, number(listFiltered(50L, "table", "", sf("department", "技术部")).get("total")));
    assertEquals(0L, number(listFiltered(50L, "table", "", sf("department", "市场部")).get("total")));
    assertEquals(1L, number(listFiltered(50L, "table", "", sf("replyStatus", "REPLIED")).get("total")));
    assertEquals(1L, number(listFiltered(50L, "table", "", sf("replyStatus", "UNREPLIED")).get("total")));
    assertEquals(
        1L,
        number(listFiltered(50L, "table", "", sf("replyStart", today, "replyEnd", today)).get("total")));
    assertEquals(
        0L,
        number(listFiltered(50L, "table", "", sf("replyStart", "2000-01-01", "replyEnd", "2000-01-02")).get("total")));
    assertEquals(
        1L,
        number(
            listFiltered(50L, "table", "", sf("submitter", "人员10", "replyStatus", "REPLIED"))
                .get("total")));
    assertEquals(
        0L,
        number(
            listFiltered(50L, "table", "", sf("submitter", "人员20", "replyStatus", "REPLIED"))
                .get("total")));
    // 通配符按字面匹配，不放大匹配范围。
    assertEquals(0L, number(listFiltered(50L, "table", "", sf("submitter", "%")).get("total")));
    // 导出复用同一筛选口径。
    Map<String, String> submitterFilter = sf("submitter", "人员10");
    assertEquals(
        1,
        rowCount(
            export.requests(
                50L, "table", "all", empty, empty, empty, "A", empty, empty, empty, empty, empty,
                submitterFilter)));
    assertEquals(
        0,
        rowCount(
            export.requests(
                50L, "table", "all", empty, empty, empty, "A", empty, empty, empty, empty, empty,
                sf("submitter", "人员20", "replyStatus", "REPLIED"))));
    // 权限隔离：普通用户与经办人不能通过筛选看到权限之外的需求。
    assertEquals(0L, number(listFiltered(20L, "mine", "", sf("submitter", "人员10")).get("total")));
    assertEquals(1L, number(listFiltered(20L, "mine", "", sf("submitter", "人员20")).get("total")));
    assertEquals(1L, number(listFiltered(30L, "pending", "", sf("submitter", "人员10")).get("total")));
    assertEquals(0L, number(listFiltered(30L, "pending", "", sf("submitter", "人员20")).get("total")));
  }

  @Test
  void fieldFiltersMatchChoiceAndTextWithinScope() throws Exception {
    String d1 = create(310, 10L, false);
    assignTo(d1, 30);
    String d2 = create(311, 20L, false);
    assignTo(d2, 40);
    jdbc.update(
        "UPDATE fm_user_form_data SET original_data=? WHERE id=?",
        "{\"title\":\"设备改造\",\"f2\":\"设备老化需要更换\",\"f3\":\"1\"}",
        310);
    jdbc.update(
        "UPDATE fm_user_form_data SET original_data=? WHERE id=?",
        "{\"title\":\"安全培训\",\"f2\":\"安全培训计划\",\"f3\":\"2\"}",
        311);
    FormFieldVO title = new FormFieldVO("f1", "需求标题", "INPUT");
    FormFieldVO content = new FormFieldVO("f2", "需求内容", "TEXTAREA");
    FormFieldVO category = new FormFieldVO("f3", "类别", "RADIO");
    category.setScheme(
        body(
            "config",
            body(
                "options",
                Arrays.asList(body("label", "设备", "value", "1"), body("label", "安全", "value", "2")))));
    FormFieldVO dept = new FormFieldVO("demandDept", "部门", "SELECT");
    when(fields.listFormFields("A"))
        .thenReturn(new ArrayList<>(Arrays.asList(title, content, category, dept)));

    Map<String, Object> byLabel =
        listFiltered(50L, "table", "A", sf("fieldFilters", "{\"f3\":\"设备\"}"));
    assertEquals(1L, number(byLabel.get("total")));
    assertEquals(
        d1, String.valueOf(((List<Map<String, Object>>) byLabel.get("rows")).get(0).get("id")));
    assertEquals(
        1L,
        number(listFiltered(50L, "table", "A", sf("fieldFilters", "{\"f3\":\"1\"}")).get("total")));
    assertEquals(
        1L,
        number(listFiltered(50L, "table", "A", sf("fieldFilters", "{\"f2\":\"老化\"}")).get("total")));
    assertEquals(
        0L,
        number(listFiltered(50L, "table", "A", sf("fieldFilters", "{\"f2\":\"不存在\"}")).get("total")));
    assertEquals(
        0L,
        number(
            listFiltered(50L, "table", "A", sf("fieldFilters", "{\"f3\":\"设备\",\"f2\":\"安全\"}"))
                .get("total")));
    assertEquals(
        1L,
        number(
            listFiltered(50L, "table", "A", sf("fieldFilters", "{\"f3\":\"设备\",\"f2\":\"老化\"}"))
                .get("total")));
    // 非法 key 与部门题 key 被忽略；无收集单或非法 JSON 不生效。
    assertEquals(
        2L,
        number(listFiltered(50L, "table", "A", sf("fieldFilters", "{\"hacker\":\"x\"}")).get("total")));
    assertEquals(
        2L,
        number(listFiltered(50L, "table", "A", sf("fieldFilters", "{\"demandDept\":\"x\"}")).get("total")));
    assertEquals(
        2L,
        number(listFiltered(50L, "table", "", sf("fieldFilters", "{\"f3\":\"设备\"}")).get("total")));
    assertEquals(
        2L,
        number(listFiltered(50L, "table", "A", sf("fieldFilters", "not-json")).get("total")));
    StringBuilder many = new StringBuilder("{");
    for (int i = 0; i < 11; i++) {
      if (i > 0) many.append(',');
      many.append("\"k").append(i).append("\":\"v\"");
    }
    many.append('}');
    assertThrows(
        BaseException.class,
        () -> listFiltered(50L, "table", "A", sf("fieldFilters", many.toString())));
    // 导出与列表一致。
    assertEquals(
        1,
        rowCount(
            export.requests(
                50L,
                "table",
                "all",
                "",
                "",
                "",
                "A",
                "",
                "",
                "",
                "",
                "",
                sf("fieldFilters", "{\"f3\":\"设备\"}"))));
    // 权限隔离：只能在自己的可见范围内筛选答案。
    assertEquals(
        0L,
        number(listFiltered(20L, "mine", "A", sf("fieldFilters", "{\"f3\":\"设备\"}")).get("total")));
    assertEquals(
        1L,
        number(listFiltered(20L, "mine", "A", sf("fieldFilters", "{\"f3\":\"安全\"}")).get("total")));
    assertEquals(
        0L,
        number(listFiltered(40L, "pending", "A", sf("fieldFilters", "{\"f3\":\"设备\"}")).get("total")));
  }

  @Test
  void deletedPageSupportsColumnFilters() {
    jdbc.update("INSERT INTO rm_demand_user_dept(user_id,dept_key) VALUES(10,'D1')");
    String d1 = create(320, 10L, false);
    assignTo(d1, 30);
    workflow.reply(d1, "REPLY", "正式回复", 30L);
    String d2 = create(321, 20L, false);
    assignTo(d2, 40);
    workflow.deleteDemand(d1, revision(d1), 50L);
    workflow.deleteDemand(d2, revision(d2), 50L);
    jdbc.update(
        "UPDATE rm_demand SET create_time=? WHERE id=?",
        Timestamp.valueOf("2026-11-01 09:00:00"),
        d1);
    String empty = "";
    assertEquals(
        1L,
        number(
            workflow.deletedDemandPage(
                50L, "A", "", "", "", "", "", sf("submitter", "人员10"), 1, 20)
                .get("total")));
    assertEquals(
        1L,
        number(
            workflow.deletedDemandPage(
                50L, "A", "", "", "", "", "", sf("handler", "人员40"), 1, 20)
                .get("total")));
    assertEquals(
        1L,
        number(
            workflow.deletedDemandPage(
                50L, "A", "", "", "", "", "", sf("department", "技术部"), 1, 20)
                .get("total")));
    assertEquals(
        1L,
        number(
            workflow.deletedDemandPage(
                50L, "A", "", "", "", "", "", sf("replyStatus", "REPLIED"), 1, 20)
                .get("total")));
    assertEquals(
        1L,
        number(
            workflow.deletedDemandPage(
                50L, "A", "", "", "", "", "", sf("createStart", "2026-10-31", "createEnd", "2026-11-02"),
                1,
                20)
                .get("total")));
    assertEquals(
        0L,
        number(
            workflow.deletedDemandPage(
                50L, "A", "", "", "", "", "", sf("createStart", "2026-12-31"), 1, 20)
                .get("total")));
    Map<String, Object> bySubmitter =
        workflow.deletedDemandPage(
            50L, "A", "", "", "", "", "", sf("submitter", "人员10"), 1, 20);
    assertEquals(
        d1,
        String.valueOf(((List<Map<String, Object>>) bySubmitter.get("rows")).get(0).get("id")));
    assertEquals(
        0L,
        number(
            workflow.deletedDemandPage(
                50L, "A", "", "", "", "", "", sf("submitter", "不存在"), 1, 20)
                .get("total")));
  }

  @Test
  void publicationsExportSupportsColumnFilters() throws Exception {
    String d1 = create(330, 10L, false);
    assignTo(d1, 30);
    outcome(d1, "ACCEPTED", "IN_PROGRESS", "采纳说明", "");
    workflow.reply(d1, "REPLY", "正式回复", 1L);
    workflow.publish(d1, body("published", true, "version", 0), 1L);
    String d2 = create(331, 20L, false);
    assignTo(d2, 40);
    outcomeBy(d2, 40L, "DEFERRED", "NONE", "暂缓说明", "");
    workflow.reply(d2, "REPLY", "正式回复", 40L);
    workflow.publish(d2, body("published", true, "version", 0), 1L);
    assertEquals(2, workflow.publications(20L, false).size());
    assertEquals(
        1,
        rowCount(export.publications(20L, "", "", "", "", "人员10", "", "", "", "", "")));
    assertEquals(
        1,
        rowCount(export.publications(20L, "", "", "", "", "", "人员40", "", "", "", "")));
    assertEquals(
        1,
        rowCount(export.publications(20L, "", "", "", "", "", "", "ACCEPTED", "", "", "")));
    assertEquals(
        1,
        rowCount(export.publications(20L, "", "", "", "", "", "", "DEFERRED", "", "", "")));
    assertEquals(
        0,
        rowCount(export.publications(20L, "", "", "", "", "", "", "REJECTED", "", "", "")));
    assertEquals(
        1,
        rowCount(export.publications(20L, "", "", "", "", "", "", "", "IN_PROGRESS", "", "")));
    assertEquals(
        2,
        rowCount(
            export.publications(20L, "", "", "", "", "", "", "", "", "2000-01-01", "2099-12-31")));
    assertEquals(
        0,
        rowCount(export.publications(20L, "", "", "", "", "", "", "", "", "2099-01-01", "")));
    assertEquals(
        0,
        rowCount(export.publications(20L, "", "", "", "", "人员10", "人员40", "", "", "", "")));
  }

  @Test
  void columnConfigResolveExposesFieldTypeAndOptions() {
    FormFieldVO category = new FormFieldVO("f3", "类别", "RADIO");
    category.setScheme(
        body(
            "config",
            body(
                "options",
                Arrays.asList(body("label", "设备", "value", "1"), body("label", "安全", "value", "2")))));
    FormFieldVO content = new FormFieldVO("f2", "需求内容", "TEXTAREA");
    when(fields.listFormFields("A"))
        .thenReturn(new ArrayList<>(Arrays.asList(category, content)));
    forms.saveColumnConfig("A", body("columns", Arrays.asList("title", "f3", "f2")), 50L);
    Map<String, Object> info = forms.columnConfigInfo("A", 50L);
    List<Map<String, Object>> columns =
        (List<Map<String, Object>>) info.get("columnConfig");
    Map<String, Map<String, Object>> byKey = columnsByKey(columns);
    assertFalse(byKey.get("title").containsKey("fieldType"));
    assertFalse(byKey.get("title").containsKey("options"));
    assertEquals("RADIO", byKey.get("f3").get("fieldType"));
    List<Map<String, String>> options = (List<Map<String, String>>) byKey.get("f3").get("options");
    assertEquals(2, options.size());
    assertEquals("设备", options.get(0).get("label"));
    assertEquals("1", options.get(0).get("value"));
    assertEquals("TEXTAREA", byKey.get("f2").get("fieldType"));
    assertTrue(((List<?>) byKey.get("f2").get("options")).isEmpty());
    Map<String, Map<String, Object>> fieldOptions = new LinkedHashMap<>();
    for (Map<String, Object> item : (List<Map<String, Object>>) info.get("fieldOptions"))
      fieldOptions.put(String.valueOf(item.get("value")), item);
    assertEquals(2, ((List<?>) fieldOptions.get("f3").get("options")).size());
    assertTrue(((List<?>) fieldOptions.get("f2").get("options")).isEmpty());
  }

  private void outcomeBy(
      String id, long userId, String decision, String progress, String reason, String completion) {
    Map<String, Object> d = store.one("SELECT revision FROM rm_demand WHERE id=?", id);
    workflow.outcome(
        id,
        body(
            "revision",
            d.get("revision"),
            "decision",
            decision,
            "progress",
            progress,
            "reason",
            reason,
            "completion",
            completion),
        userId);
  }

  private Map<String, String> sf(Object... pairs) {
    Map<String, String> m = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2)
      m.put(pairs[i].toString(), pairs[i + 1] == null ? "" : pairs[i + 1].toString());
    return m;
  }

  private Map<String, Object> listFiltered(
      Long userId, String scope, String formKey, Map<String, String> filters) {
    return workflow.list(
        userId,
        scope,
        "all",
        "",
        "",
        "",
        formKey,
        "",
        "",
        "",
        "",
        "",
        filters,
        1,
        20);
  }

  private Map<String, Object> listDue(Long userId, String scope, String dueStatus) {
    String empty = "";
    return workflow.list(
        userId,
        scope,
        "all",
        empty,
        empty,
        empty,
        "A",
        empty,
        empty,
        empty,
        dueStatus,
        1,
        20);
  }

  private Map<String, Object> listHandled(Long userId, String status) {
    String empty = "";
    return workflow.list(
        userId, "handled", status, empty, empty, empty, empty, empty, empty, empty, 1, 20);
  }

  private DemandExport.ExportFile exportHandled(Long userId, String status) {
    String empty = "";
    return export.requests(
        userId, "handled", status, empty, empty, empty, empty, empty, empty, empty);
  }
}
