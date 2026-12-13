package com.coolxer.component;

import com.coolxer.commons.constant.SystemBuiltInConstants;
import com.coolxer.commons.constant.DihAccessConstants;
import com.coolxer.commons.constant.NotificationConstants;
import com.coolxer.commons.constant.WorkOrderConstants;
import com.coolxer.commons.enums.DashboardType;
import com.coolxer.commons.enums.MenuLevel;
import com.coolxer.commons.enums.MenuType;
import com.coolxer.dao.mysql.entity.*;
import com.coolxer.dao.mysql.repository.*;
import com.coolxer.service.system.PushTaskService;
import com.coolxer.service.system.SystemInfoService;
import com.coolxer.service.workorder.WorkOrderTemplateInitializer;
import com.coolxer.utils.BCrypt;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 系统数据初始化
 */
@Slf4j
@Service
public class DataInitiator {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserRoleRepository userRoleRepository;

    @Autowired
    private MenuRepository menuRepository;

    @Autowired
    private RolePermissionRepository rolePermissionRepository;

    @Autowired
    private DashboardRepository dashboardRepository;

    @Autowired
    private PushTaskService pushTaskService;

    @Autowired
    private SystemInfoRepository systemInfoRepository;

    @Autowired
    private WorkOrderTemplateInitializer workOrderTemplateInitializer;

    @Autowired
    private ResourceLoader resourceLoader;

    @Value("${app.bootstrap.super-admin-password:}")
    private String bootstrapSuperAdminPassword;

    @Value("${app.bootstrap.admin-password:}")
    private String bootstrapAdminPassword;

    @Value("${zenvis.version:1.0.0}")
    private String productVersion;


    public void initData() {

        // 用户自定义看板
        initDefaultDashboard();

        // 初始化菜单权限
        initDefaultPermission();

        // AI分析任务已迁移到 DIH 抽屉，清理历史低代码菜单及权限
        removeLegacyAnalysisTaskMenu();

        // 更新内置菜单名称
        updateBuiltInMenuNames();

        // 补充业务应用服务菜单并继承父菜单权限
        ensureBusinessServiceMenu();

        // 补充通知管理菜单并继承系统管理权限
        ensureNotificationMenu();

        // 补充工单管理菜单，工作台默认授予存量角色
        ensureWorkOrderMenus();

        // 初始化工单通用流程模板
        ensureWorkOrderTemplates();

        // DIH 功能权限：首次创建时为存量角色补授
        ensureDihAccessPermission();

        // 初始化超级管理员账号
        initDefaultSuperAdminUser();

        // 初始化管理员账号
        initDefaultAdminUser();

        // 初始化系统信息
        initDefaultSystemInfo();

    }

    /**
     * 初始化默认看板
     */
    private void initDefaultDashboard() {
        Dashboard systemDashboard = dashboardRepository.findByCode("system-board").orElse(null);
        if (systemDashboard == null) {
            List<Dashboard> existingDashboards = dashboardRepository.findAll();
            systemDashboard = new Dashboard()
                    .setName("系统状态总览")
                    .setCode("system-board")
                    .setType(DashboardType.BUILT)
                    .setUrl("");
            if (CollectionUtils.isEmpty(existingDashboards)) {
                systemDashboard.setIsDefault(true);
                dashboardRepository.save(systemDashboard);
                return;
            }
            dashboardRepository.save(systemDashboard);
        }
        normalizeDefaultDashboard(systemDashboard);
    }

    private void normalizeDefaultDashboard(Dashboard systemDashboard) {
        List<Dashboard> dashboards = new ArrayList<>(dashboardRepository.findAll());
        if (dashboards.stream().noneMatch(item -> "system-board".equals(item.getCode()))) {
            dashboards.add(systemDashboard);
        }
        List<Dashboard> defaults = dashboards.stream()
                .filter(item -> Boolean.TRUE.equals(item.getIsDefault()))
                .toList();
        if (defaults.size() == 1) {
            return;
        }
        Dashboard retained = dashboards.stream()
                .filter(item -> "system-board".equals(item.getCode()))
                .findFirst()
                .orElse(systemDashboard);
        dashboards.forEach(item -> item.setIsDefault(item == retained));
        dashboardRepository.saveAll(dashboards);
        if (defaults.isEmpty()) {
            log.info("已将系统状态总览设置为默认看板");
        } else {
            log.warn("检测到多个默认看板，已保留系统状态总览为唯一默认看板");
        }
    }

    /**
     * 初始化默认权限列表
     */
    private void initDefaultPermission() {
        if (CollectionUtils.isEmpty(menuRepository.findAll())) {
            // 需要初始化
            Menu dashboardMenu = menuRepository.save(new Menu().setName("大屏看板").setType(MenuType.BUILT_APP).setRoute("dashboard").setIsEditable(false).setParentId(0).setOrderNumber(1).setLevel(MenuLevel.LEVEL_1));

            Menu retrievalMenu = menuRepository.save(new Menu().setName("全局检索").setType(MenuType.BUILT_APP).setRoute("retrieval").setIsEditable(false).setParentId(0).setOrderNumber(2).setLevel(MenuLevel.LEVEL_1));

            Menu policyMenu = menuRepository.save(new Menu().setName("配置管理").setType(MenuType.BUILT_APP).setRoute("policy").setIsEditable(false).setParentId(0).setOrderNumber(3).setLevel(MenuLevel.LEVEL_1));
            menuRepository.save(new Menu().setName("元数据配置").setType(MenuType.POLICY_CONFIG).setRoute(MenuType.POLICY_CONFIG.getRoute()).setParams("meta").setIsEditable(false).setParentId(policyMenu.getId()).setOrderNumber(1).setLevel(MenuLevel.LEVEL_2));
            menuRepository.save(new Menu().setName("静态页面配置").setType(MenuType.POLICY_CONFIG).setRoute(MenuType.POLICY_CONFIG.getRoute()).setParams("html-page").setIsEditable(false).setParentId(policyMenu.getId()).setOrderNumber(2).setLevel(MenuLevel.LEVEL_2));

            Menu serviceMenu = menuRepository.save(new Menu().setName("服务管理").setType(MenuType.BUILT_APP).setRoute("system").setIsEditable(false).setParentId(0).setOrderNumber(4).setLevel(MenuLevel.LEVEL_1));
            menuRepository.save(new Menu().setName("数据推送服务").setType(MenuType.LOW_CODE_PAGE).setRoute(MenuType.LOW_CODE_PAGE.getRoute()).setParams("push-task").setIsEditable(false).setParentId(serviceMenu.getId()).setOrderNumber(1).setLevel(MenuLevel.LEVEL_2));
            menuRepository.save(new Menu().setName("业务应用服务").setType(MenuType.LOW_CODE_PAGE).setRoute(MenuType.LOW_CODE_PAGE.getRoute()).setParams("business-service").setIsEditable(false).setParentId(serviceMenu.getId()).setOrderNumber(2).setLevel(MenuLevel.LEVEL_2));

            menuRepository.save(buildWorkOrderParentMenu(5));

            // 插件管理作为一级菜单
            menuRepository.save(new Menu().setName("插件管理").setType(MenuType.LOW_CODE_PAGE).setRoute(MenuType.LOW_CODE_PAGE.getRoute()).setParams("plugin").setIsEditable(false).setParentId(0).setOrderNumber(6).setLevel(MenuLevel.LEVEL_1));

            Menu systemMenu = menuRepository.save(new Menu().setName("系统管理").setType(MenuType.BUILT_APP).setRoute("system").setIsEditable(false).setParentId(0).setOrderNumber(7).setLevel(MenuLevel.LEVEL_1));
            menuRepository.save(new Menu().setName("菜单管理").setType(MenuType.LOW_CODE_PAGE).setRoute(MenuType.LOW_CODE_PAGE.getRoute()).setParams("menu").setIsEditable(false).setParentId(systemMenu.getId()).setOrderNumber(1).setLevel(MenuLevel.LEVEL_2));
            menuRepository.save(new Menu().setName("看板管理").setType(MenuType.LOW_CODE_PAGE).setRoute(MenuType.LOW_CODE_PAGE.getRoute()).setParams("dashboard").setIsEditable(false).setParentId(systemMenu.getId()).setOrderNumber(2).setLevel(MenuLevel.LEVEL_2));
            menuRepository.save(new Menu().setName("Skill 管理").setType(MenuType.LOW_CODE_PAGE).setRoute(MenuType.LOW_CODE_PAGE.getRoute()).setParams("skill").setIsEditable(false).setParentId(systemMenu.getId()).setOrderNumber(3).setLevel(MenuLevel.LEVEL_2));
            menuRepository.save(new Menu().setName("MCP 服务").setType(MenuType.LOW_CODE_PAGE).setRoute(MenuType.LOW_CODE_PAGE.getRoute()).setParams("mcp").setIsEditable(false).setParentId(systemMenu.getId()).setOrderNumber(4).setLevel(MenuLevel.LEVEL_2));
            menuRepository.save(new Menu().setName("RAG 文档管理").setType(MenuType.LOW_CODE_PAGE).setRoute(MenuType.LOW_CODE_PAGE.getRoute()).setParams("vectorstore").setIsEditable(false).setParentId(systemMenu.getId()).setOrderNumber(5).setLevel(MenuLevel.LEVEL_2));
            menuRepository.save(new Menu().setName("用户管理").setType(MenuType.LOW_CODE_PAGE).setRoute(MenuType.LOW_CODE_PAGE.getRoute()).setParams("user").setIsEditable(false).setParentId(systemMenu.getId()).setOrderNumber(6).setLevel(MenuLevel.LEVEL_2));
            menuRepository.save(new Menu().setName("角色管理").setType(MenuType.LOW_CODE_PAGE).setRoute(MenuType.LOW_CODE_PAGE.getRoute()).setParams("role").setIsEditable(false).setParentId(systemMenu.getId()).setOrderNumber(7).setLevel(MenuLevel.LEVEL_2));
            menuRepository.save(new Menu().setName(NotificationConstants.MENU_NAME).setType(MenuType.LOW_CODE_PAGE).setRoute(MenuType.LOW_CODE_PAGE.getRoute()).setParams(NotificationConstants.MENU_PARAMS).setIsEditable(false).setParentId(systemMenu.getId()).setOrderNumber(8).setLevel(MenuLevel.LEVEL_2));
            menuRepository.save(new Menu().setName("关于产品").setType(MenuType.BUILT_APP).setRoute("system-about").setIsEditable(false).setParentId(systemMenu.getId()).setOrderNumber(9).setLevel(MenuLevel.LEVEL_2));

        }


    }

    /**
     * 删除旧版本中位于服务管理下的内置 AI分析任务 AMIS 菜单。
     * 用户自行创建的可编辑菜单不在迁移范围内。
     */
    private void removeLegacyAnalysisTaskMenu() {
        List<Menu> legacyMenus = menuRepository.findAll().stream()
                .filter(menu -> Boolean.FALSE.equals(menu.getIsEditable()))
                .filter(menu -> MenuType.LOW_CODE_PAGE == menu.getType())
                .filter(menu -> "analysis-task".equals(menu.getParams()))
                .toList();
        for (Menu menu : legacyMenus) {
            List<RolePermission> permissions = rolePermissionRepository.findByPermissionId(menu.getId());
            if (CollectionUtils.isNotEmpty(permissions)) {
                rolePermissionRepository.deleteAll(permissions);
            }
            menuRepository.delete(menu);
        }
        if (CollectionUtils.isNotEmpty(legacyMenus)) {
            log.info("已清理 {} 个历史 AI分析任务低代码菜单，功能入口已迁移到 DIH 抽屉", legacyMenus.size());
        }
    }

    /**
     * 更新已有环境中的内置菜单名称。
     */
    private void updateBuiltInMenuNames() {
        List<Menu> updatedMenus = menuRepository.findAll().stream()
                .filter(menu -> Boolean.FALSE.equals(menu.getIsEditable()))
                .filter(menu -> MenuType.LOW_CODE_PAGE == menu.getType())
                .filter(this::updateBuiltInMenuName)
                .toList();
        if (CollectionUtils.isNotEmpty(updatedMenus)) {
            menuRepository.saveAll(updatedMenus);
            log.info("已更新 {} 个内置菜单名称", updatedMenus.size());
        }
    }

    private boolean updateBuiltInMenuName(Menu menu) {
        if ("push-task".equals(menu.getParams()) && "数推服务".equals(menu.getName())) {
            menu.setName("数据推送服务");
            return true;
        }
        return false;
    }

    /**
     * 为已有环境幂等补充业务应用服务菜单，并让已拥有服务管理权限的角色继承该子菜单。
     */
    private void ensureBusinessServiceMenu() {
        List<Menu> menus = menuRepository.findAll();
        Menu serviceMenu = menus.stream()
                .filter(menu -> Integer.valueOf(0).equals(menu.getParentId()))
                .filter(menu -> "服务管理".equals(menu.getName()))
                .filter(menu -> Boolean.FALSE.equals(menu.getIsEditable()))
                .findFirst()
                .orElse(null);
        if (serviceMenu == null) {
            log.warn("未找到内置服务管理菜单，跳过业务应用服务菜单初始化");
            return;
        }

        Menu businessServiceMenu = menus.stream()
                .filter(menu -> serviceMenu.getId().equals(menu.getParentId()))
                .filter(menu -> "business-service".equals(menu.getParams()))
                .findFirst()
                .orElse(null);
        if (businessServiceMenu == null) {
            businessServiceMenu = menuRepository.save(new Menu()
                    .setName("业务应用服务")
                    .setType(MenuType.LOW_CODE_PAGE)
                    .setRoute(MenuType.LOW_CODE_PAGE.getRoute())
                    .setParams("business-service")
                    .setIsEditable(false)
                    .setParentId(serviceMenu.getId())
                    .setOrderNumber(2)
                    .setLevel(MenuLevel.LEVEL_2));
            log.info("已新增内置业务应用服务菜单");
        } else if (!Integer.valueOf(2).equals(businessServiceMenu.getOrderNumber())) {
            businessServiceMenu.setOrderNumber(2);
            businessServiceMenu = menuRepository.save(businessServiceMenu);
            log.info("已更新内置业务应用服务菜单顺序");
        }

        Integer permissionId = businessServiceMenu.getId();
        List<RolePermission> inheritedPermissions = rolePermissionRepository
                .findByPermissionId(serviceMenu.getId()).stream()
                .map(RolePermission::getRoleId)
                .distinct()
                .filter(roleId -> rolePermissionRepository
                        .findByRoleIdAndPermissionId(roleId, permissionId) == null)
                .map(roleId -> new RolePermission(roleId, permissionId))
                .toList();
        if (CollectionUtils.isNotEmpty(inheritedPermissions)) {
            rolePermissionRepository.saveAll(inheritedPermissions);
            log.info("已为 {} 个角色继承业务应用服务菜单权限", inheritedPermissions.size());
        }
    }

    /**
     * 为已有环境幂等补充通知管理菜单，并让已拥有系统管理权限的角色继承该子菜单。
     */
    private void ensureNotificationMenu() {
        List<Menu> menus = menuRepository.findAll();
        Menu systemMenu = menus.stream()
                .filter(menu -> Integer.valueOf(0).equals(menu.getParentId()))
                .filter(menu -> "系统管理".equals(menu.getName()))
                .filter(menu -> Boolean.FALSE.equals(menu.getIsEditable()))
                .findFirst()
                .orElse(null);
        if (systemMenu == null) {
            log.warn("未找到内置系统管理菜单，跳过通知管理菜单初始化");
            return;
        }

        Menu notificationMenu = menus.stream()
                .filter(menu -> systemMenu.getId().equals(menu.getParentId()))
                .filter(menu -> MenuType.LOW_CODE_PAGE == menu.getType())
                .filter(menu -> NotificationConstants.MENU_PARAMS.equals(menu.getParams()))
                .findFirst()
                .orElse(null);
        if (notificationMenu == null) {
            notificationMenu = menuRepository.save(new Menu()
                    .setName(NotificationConstants.MENU_NAME)
                    .setType(MenuType.LOW_CODE_PAGE)
                    .setRoute(MenuType.LOW_CODE_PAGE.getRoute())
                    .setParams(NotificationConstants.MENU_PARAMS)
                    .setIsEditable(false)
                    .setParentId(systemMenu.getId())
                    .setOrderNumber(8)
                    .setLevel(MenuLevel.LEVEL_2));
            log.info("已新增内置通知管理菜单");
        } else if (!Integer.valueOf(8).equals(notificationMenu.getOrderNumber())) {
            notificationMenu.setOrderNumber(8);
            notificationMenu = menuRepository.save(notificationMenu);
            log.info("已更新内置通知管理菜单顺序");
        }

        Menu aboutMenu = menus.stream()
                .filter(menu -> systemMenu.getId().equals(menu.getParentId()))
                .filter(menu -> "system-about".equals(menu.getRoute()))
                .findFirst()
                .orElse(null);
        if (aboutMenu != null && Integer.valueOf(8).equals(aboutMenu.getOrderNumber())) {
            aboutMenu.setOrderNumber(9);
            menuRepository.save(aboutMenu);
            log.info("已调整关于产品菜单顺序以保留通知管理入口");
        }

        Integer permissionId = notificationMenu.getId();
        List<RolePermission> inheritedPermissions = rolePermissionRepository
                .findByPermissionId(systemMenu.getId()).stream()
                .map(RolePermission::getRoleId)
                .distinct()
                .filter(roleId -> rolePermissionRepository
                        .findByRoleIdAndPermissionId(roleId, permissionId) == null)
                .map(roleId -> new RolePermission(roleId, permissionId))
                .toList();
        if (CollectionUtils.isNotEmpty(inheritedPermissions)) {
            rolePermissionRepository.saveAll(inheritedPermissions);
            log.info("已为 {} 个角色继承通知管理菜单权限", inheritedPermissions.size());
        }
    }

    /**
     * 确保 DIH 功能权限存在。仅在首次创建时补授存量角色，避免覆盖管理员后续撤销。
     */
    private void ensureDihAccessPermission() {
        if (menuRepository.findFirstByTypeAndParams(
                MenuType.FUNCTION, DihAccessConstants.PERMISSION_PARAMS).isPresent()) {
            return;
        }
        Menu dihMenu = menuRepository.save(new Menu()
                .setName(DihAccessConstants.PERMISSION_NAME)
                .setType(MenuType.FUNCTION)
                .setRoute("")
                .setParams(DihAccessConstants.PERMISSION_PARAMS)
                .setIsEditable(false)
                .setParentId(0)
                .setOrderNumber(99)
                .setLevel(MenuLevel.LEVEL_1)
                .setSource("default"));

        List<Role> roles = roleRepository.findAll();
        if (CollectionUtils.isEmpty(roles)) {
            log.info("已创建 DIH 智能体访问功能权限，暂无存量角色需要补授");
            return;
        }
        List<RolePermission> permissions = roles.stream()
                .filter(role -> role.getId() != null)
                .map(role -> new RolePermission(role.getId(), dihMenu.getId()))
                .toList();
        rolePermissionRepository.saveAll(permissions);
        log.info("已创建 DIH 智能体访问功能权限，并为 {} 个存量角色补授", permissions.size());
    }

    /**
     * 幂等初始化工单管理菜单。工作台在首次创建时授予存量角色，
     * 工单列表和模板管理仅由超级管理员默认可见，后续通过角色管理分配。
     */
    private void ensureWorkOrderMenus() {
        List<Menu> menus = menuRepository.findAll();
        Menu parent = menus.stream()
                .filter(menu -> Integer.valueOf(0).equals(menu.getParentId()))
                .filter(menu -> MenuType.BUILT_APP == menu.getType())
                .filter(menu -> WorkOrderConstants.MENU_PARENT_ROUTE.equals(menu.getRoute()))
                .findFirst()
                .orElse(null);
        if (parent == null) {
            parent = menuRepository.save(buildWorkOrderParentMenu(7));
            log.info("已新增内置工单管理菜单");
        }

        Integer parentId = parent.getId();
        boolean workbenchCreated = menus.stream().noneMatch(item ->
                parentId.equals(item.getParentId())
                        && MenuType.LOW_CODE_PAGE == item.getType()
                        && WorkOrderConstants.MENU_WORKBENCH_PARAMS.equals(item.getParams()));
        Menu workbench = ensureWorkOrderChild(parentId, menus,
                WorkOrderConstants.MENU_WORKBENCH_NAME,
                WorkOrderConstants.MENU_WORKBENCH_PARAMS, 1);
        ensureWorkOrderChild(parentId, menus,
                WorkOrderConstants.MENU_MANAGE_NAME,
                WorkOrderConstants.MENU_MANAGE_PARAMS, 2);
        ensureWorkOrderChild(parentId, menus,
                WorkOrderConstants.MENU_TEMPLATE_NAME,
                WorkOrderConstants.MENU_TEMPLATE_PARAMS, 3);

        if (!workbenchCreated || workbench == null) {
            return;
        }
        List<RolePermission> permissions = roleRepository.findAll().stream()
                .filter(role -> role.getId() != null)
                .map(role -> new RolePermission(role.getId(), workbench.getId()))
                .toList();
        if (!permissions.isEmpty()) {
            rolePermissionRepository.saveAll(permissions);
            log.info("已为 {} 个存量角色授予工单工作台权限", permissions.size());
        }
    }

    /**
     * 首次初始化使用 5 放在服务管理之后；非空旧库补齐时使用 7 保持原末尾顺序。
     */
    private Menu buildWorkOrderParentMenu(int orderNumber) {
        return new Menu()
                .setName(WorkOrderConstants.MENU_PARENT_NAME)
                .setType(MenuType.BUILT_APP)
                .setRoute(WorkOrderConstants.MENU_PARENT_ROUTE)
                .setIsEditable(false)
                .setParentId(0)
                .setOrderNumber(orderNumber)
                .setLevel(MenuLevel.LEVEL_1)
                .setSource("default");
    }

    private Menu ensureWorkOrderChild(Integer parentId,
                                      List<Menu> menus,
                                      String name,
                                      String params,
                                      int orderNumber) {
        Menu menu = menus.stream()
                .filter(item -> parentId.equals(item.getParentId()))
                .filter(item -> MenuType.LOW_CODE_PAGE == item.getType())
                .filter(item -> params.equals(item.getParams()))
                .findFirst()
                .orElse(null);
        if (menu == null) {
            menu = menuRepository.save(new Menu()
                    .setName(name)
                    .setType(MenuType.LOW_CODE_PAGE)
                    .setRoute(MenuType.LOW_CODE_PAGE.getRoute())
                    .setParams(params)
                    .setIsEditable(false)
                    .setParentId(parentId)
                    .setOrderNumber(orderNumber)
                    .setLevel(MenuLevel.LEVEL_2)
                    .setSource("default"));
            log.info("已新增内置工单菜单: {}", params);
            return menu;
        }
        boolean changed = false;
        if (!name.equals(menu.getName())) {
            menu.setName(name);
            changed = true;
        }
        if (!Integer.valueOf(orderNumber).equals(menu.getOrderNumber())) {
            menu.setOrderNumber(orderNumber);
            changed = true;
        }
        if (Boolean.TRUE.equals(menu.getIsEditable())) {
            menu.setIsEditable(false);
            changed = true;
        }
        return changed ? menuRepository.save(menu) : menu;
    }

    private void ensureWorkOrderTemplates() {
        try {
            workOrderTemplateInitializer.ensureDefaults();
        } catch (RuntimeException e) {
            log.warn("初始化通用工单模板失败，将在下次启动时重试", e);
        }
    }

    /**
     * 默认创建机构管理员
     */
    private void initDefaultAdminUser() {
        String defaultAdminEmail = "admin@admin.com";
        String email = defaultAdminEmail;
        User user = userRepository.findByEmail(email);
        if (user == null) {
            // 初始化机构管理员角色
            String adminRole = "机构管理员";
            String defaultAdminPassword = hashBootstrapPassword(
                    bootstrapAdminPassword, "ZENVIS_BOOTSTRAP_ADMIN_PASSWORD");

            Role role = new Role();
            role.setName(adminRole);
            role = roleRepository.save(role);

            // 初始化机构管理员用户
            user = new User();
            user.setEmail(email);
            user.setName(adminRole);
            user.setPassword(defaultAdminPassword);
            user = userRepository.save(user);

            // 初始化机构管理员用户角色
            UserRole userRole = new UserRole();
            userRole.setUserId(user.getId());
            userRole.setRoleId(role.getId());
            userRoleRepository.save(userRole);

            // 权限菜单
            List<Menu> menuList = menuRepository.findAll();

            Role finalRole = role;
            List<RolePermission> rolePermissionList = menuList.stream().map(p -> {
                RolePermission rolePermission = new RolePermission();
                rolePermission.setRoleId(finalRole.getId());
                rolePermission.setPermissionId(p.getId());
                return rolePermission;
            }).toList();

            rolePermissionRepository.saveAll(rolePermissionList);

        }

    }

    /**
     * 默认创建超级管理员
     */
    @Transactional(transactionManager = "mysqlTransactionManager", rollbackFor = Exception.class)
    public void initDefaultSuperAdminUser() {
        User user = findOrCreateSuperAdminUser();
        Role role = findOrCreateSuperAdminRole();
        UserRole userRole = userRoleRepository.findByUserId(user.getId());
        if (userRole == null) {
            userRole = new UserRole();
            userRole.setUserId(user.getId());
        }
        if (userRole.getRoleId() != role.getId()) {
            userRole.setRoleId(role.getId());
            userRoleRepository.save(userRole);
        }
        syncSuperAdminRolePermissions(role.getId());
    }

    private Role findOrCreateSuperAdminRole() {
        List<Role> namedRoles = roleRepository.findByName(SystemBuiltInConstants.SUPER_ADMIN_ROLE_NAME);
        List<Role> roles = roleRepository.findByIsSuperAdmin(true);
        Role role = CollectionUtils.isEmpty(namedRoles)
                ? (CollectionUtils.isEmpty(roles) ? null : roles.get(0))
                : namedRoles.get(0);
        if (role == null) {
            role = new Role();
            role.setName(SystemBuiltInConstants.SUPER_ADMIN_ROLE_NAME);
            role.setIsSuperAdmin(true);
            return roleRepository.save(role);
        }
        boolean needSave = false;
        if (!SystemBuiltInConstants.SUPER_ADMIN_ROLE_NAME.equals(role.getName())) {
            role.setName(SystemBuiltInConstants.SUPER_ADMIN_ROLE_NAME);
            needSave = true;
        }
        if (!Boolean.TRUE.equals(role.getIsSuperAdmin())) {
            role.setIsSuperAdmin(true);
            needSave = true;
        }
        return needSave ? roleRepository.save(role) : role;
    }

    private User findOrCreateSuperAdminUser() {
        User user = userRepository.findByEmail(SystemBuiltInConstants.SUPER_ADMIN_EMAIL);
        List<User> users = userRepository.findByIsSuperAdmin(true);
        if (user == null && CollectionUtils.isNotEmpty(users)) {
            user = users.get(0);
        }
        if (user == null) {
            user = new User();
            user.setEmail(SystemBuiltInConstants.SUPER_ADMIN_EMAIL);
            user.setName(SystemBuiltInConstants.SUPER_ADMIN_NAME);
            user.setPassword(hashBootstrapPassword(
                    bootstrapSuperAdminPassword, "ZENVIS_BOOTSTRAP_SUPER_ADMIN_PASSWORD"));
            user.setIsSuperAdmin(true);
            return userRepository.save(user);
        }
        boolean needSave = false;
        if (!SystemBuiltInConstants.SUPER_ADMIN_EMAIL.equals(user.getEmail())) {
            user.setEmail(SystemBuiltInConstants.SUPER_ADMIN_EMAIL);
            needSave = true;
        }
        if (!SystemBuiltInConstants.SUPER_ADMIN_NAME.equals(user.getName())) {
            user.setName(SystemBuiltInConstants.SUPER_ADMIN_NAME);
            needSave = true;
        }
        if (!Boolean.TRUE.equals(user.getIsSuperAdmin())) {
            user.setIsSuperAdmin(true);
            needSave = true;
        }
        return needSave ? userRepository.save(user) : user;
    }

    private String hashBootstrapPassword(String password, String environmentName) {
        if (StringUtils.isBlank(password)) {
            throw new IllegalStateException(environmentName
                    + " 未配置，无法为全新环境创建内置管理员账号");
        }
        return BCrypt.hashpw(password, BCrypt.GENSALT_DEFAULT);
    }

    private void syncSuperAdminRolePermissions(Integer roleId) {
        List<Menu> menuList = menuRepository.findAll();
        Set<Integer> existingPermissionIds = new HashSet<>(rolePermissionRepository.findByRoleId(roleId)
                .stream()
                .map(RolePermission::getPermissionId)
                .toList());
        List<RolePermission> missingPermissions = menuList.stream()
                .filter(menu -> !existingPermissionIds.contains(menu.getId()))
                .map(menu -> new RolePermission(roleId, menu.getId()))
                .toList();
        rolePermissionRepository.saveAll(missingPermissions);
    }

    /**
     * 初始化默认系统信息
     */
    private void initDefaultSystemInfo() {
        if (systemInfoRepository.findById(1).isEmpty()) {
            // 需要初始化默认系统信息
            SystemInfo systemInfo = new SystemInfo();
            systemInfo.setId(1);
            systemInfo.setSystemIcon("/system-files/" + SystemInfoService.SYSTEM_ICON_FILENAME);
            systemInfo.setSystemLogo("/system-files/" + SystemInfoService.SYSTEM_LOGO_FILENAME);
            systemInfo.setSystemBanner("/system-files/" + SystemInfoService.SYSTEM_BANNER_FILENAME);
            systemInfo.setSystemTitle("ZenVis");
            systemInfo.setSystemSubtitle("Unified Situation Awareness");
            systemInfo.setProductName("数据分析应用框架");
            systemInfo.setProductVersion(productVersion);
            systemInfo.setProductIntroduction("一个基于配置实现的数据存储、可视化及业务扩展的框架平台，实现在通用的数据分析框架之上构建业务应用。提供智能分析能力，全方位满足数据处理、展示、扩展与深度分析需求。");
            systemInfo.setServicePhone("待补充");
            systemInfo.setServiceEmail("coolxer@163.com");
            systemInfo.setTechnicalEmail("coolxer@163.com");
            systemInfo.setIntegrateLink("https://zenvis.coolxer.com");
            systemInfo.setCopyright("Copyright  2026 coolXer社区团队. All rights reserved.");
            systemInfoRepository.save(systemInfo);
            log.info("初始化默认系统信息完成");
        }
    }

}
