package com.coolxer.component;

import com.coolxer.commons.constant.WorkOrderConstants;
import com.coolxer.commons.enums.MenuLevel;
import com.coolxer.commons.enums.MenuType;
import com.coolxer.dao.mysql.entity.Menu;
import com.coolxer.dao.mysql.repository.MenuRepository;
import com.coolxer.dao.mysql.repository.RoleRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DataInitiatorMenuTest {

    @Mock
    private MenuRepository menuRepository;

    @Mock
    private RoleRepository roleRepository;

    @Test
    void firstInitializationPlacesWorkOrderAfterServiceManagement() {
        List<Menu> menus = new ArrayList<>();
        AtomicInteger nextId = new AtomicInteger(1);
        when(menuRepository.findAll()).thenAnswer(invocation -> new ArrayList<>(menus));
        when(menuRepository.save(any(Menu.class))).thenAnswer(invocation -> {
            Menu menu = invocation.getArgument(0);
            if (menu.getId() == null) {
                menu.setId(nextId.getAndIncrement());
            }
            menus.removeIf(existing -> existing.getId().equals(menu.getId()));
            menus.add(menu);
            return menu;
        });
        when(roleRepository.findAll()).thenReturn(List.of());

        DataInitiator initiator = initiator();

        ReflectionTestUtils.invokeMethod(initiator, "initDefaultPermission");
        ReflectionTestUtils.invokeMethod(initiator, "ensureWorkOrderMenus");

        List<Menu> topLevelMenus = menus.stream()
                .filter(menu -> Integer.valueOf(0).equals(menu.getParentId()))
                .sorted(Comparator.comparing(Menu::getOrderNumber))
                .toList();
        assertThat(topLevelMenus)
                .extracting(Menu::getName, Menu::getOrderNumber)
                .containsExactly(
                        tuple("大屏看板", 1),
                        tuple("全局检索", 2),
                        tuple("配置管理", 3),
                        tuple("服务管理", 4),
                        tuple("工单管理", 5),
                        tuple("插件管理", 6),
                        tuple("系统管理", 7));

        Menu workOrderMenu = topLevelMenus.stream()
                .filter(menu -> WorkOrderConstants.MENU_PARENT_NAME.equals(menu.getName()))
                .findFirst()
                .orElseThrow();
        assertThat(menus)
                .filteredOn(menu -> workOrderMenu.getId().equals(menu.getParentId()))
                .extracting(Menu::getParams, Menu::getOrderNumber)
                .containsExactly(
                        tuple(WorkOrderConstants.MENU_WORKBENCH_PARAMS, 1),
                        tuple(WorkOrderConstants.MENU_MANAGE_PARAMS, 2),
                        tuple(WorkOrderConstants.MENU_TEMPLATE_PARAMS, 3));
    }

    @Test
    void existingEnvironmentWithoutWorkOrderKeepsWorkOrderAtEnd() {
        List<Menu> existingMenus = List.of(
                topLevelMenu(1, "大屏看板", MenuType.BUILT_APP, "dashboard", 1),
                topLevelMenu(2, "全局检索", MenuType.BUILT_APP, "retrieval", 2),
                topLevelMenu(3, "配置管理", MenuType.BUILT_APP, "policy", 3),
                topLevelMenu(4, "服务管理", MenuType.BUILT_APP, "system", 4),
                topLevelMenu(5, "插件管理", MenuType.LOW_CODE_PAGE, MenuType.LOW_CODE_PAGE.getRoute(), 5),
                topLevelMenu(6, "系统管理", MenuType.BUILT_APP, "system", 6));
        List<Menu> savedMenus = new ArrayList<>();
        AtomicInteger nextId = new AtomicInteger(100);
        when(menuRepository.findAll()).thenReturn(existingMenus);
        when(menuRepository.save(any(Menu.class))).thenAnswer(invocation -> {
            Menu menu = invocation.getArgument(0);
            if (menu.getId() == null) {
                menu.setId(nextId.getAndIncrement());
            }
            savedMenus.add(menu);
            return menu;
        });
        when(roleRepository.findAll()).thenReturn(List.of());

        DataInitiator initiator = initiator();

        ReflectionTestUtils.invokeMethod(initiator, "ensureWorkOrderMenus");

        Menu workOrderMenu = savedMenus.stream()
                .filter(menu -> Integer.valueOf(0).equals(menu.getParentId()))
                .filter(menu -> WorkOrderConstants.MENU_PARENT_NAME.equals(menu.getName()))
                .findFirst()
                .orElseThrow();
        assertThat(workOrderMenu.getOrderNumber()).isEqualTo(7);
        assertThat(existingMenus)
                .extracting(Menu::getName, Menu::getOrderNumber)
                .containsExactly(
                        tuple("大屏看板", 1),
                        tuple("全局检索", 2),
                        tuple("配置管理", 3),
                        tuple("服务管理", 4),
                        tuple("插件管理", 5),
                        tuple("系统管理", 6));
    }

    @Test
    void existingWorkOrderMenuKeepsOrderAndNormalizesChildren() {
        Menu workOrderMenu = topLevelMenu(
                100, WorkOrderConstants.MENU_PARENT_NAME, MenuType.BUILT_APP,
                WorkOrderConstants.MENU_PARENT_ROUTE, 7);
        Menu workbench = childMenu(
                101, "旧工作台", WorkOrderConstants.MENU_WORKBENCH_PARAMS, 9, true, 100);
        Menu template = childMenu(
                102, "旧模板", WorkOrderConstants.MENU_TEMPLATE_PARAMS, 8, true, 100);
        List<Menu> existingMenus = List.of(workOrderMenu, workbench, template);
        List<Menu> savedMenus = new ArrayList<>();
        AtomicInteger nextId = new AtomicInteger(200);
        when(menuRepository.findAll()).thenReturn(existingMenus);
        when(menuRepository.save(any(Menu.class))).thenAnswer(invocation -> {
            Menu menu = invocation.getArgument(0);
            if (menu.getId() == null) {
                menu.setId(nextId.getAndIncrement());
            }
            savedMenus.add(menu);
            return menu;
        });

        DataInitiator initiator = initiator();

        ReflectionTestUtils.invokeMethod(initiator, "ensureWorkOrderMenus");

        assertThat(workOrderMenu.getOrderNumber()).isEqualTo(7);
        assertThat(workbench.getName()).isEqualTo(WorkOrderConstants.MENU_WORKBENCH_NAME);
        assertThat(workbench.getOrderNumber()).isEqualTo(1);
        assertThat(workbench.getIsEditable()).isFalse();
        assertThat(template.getName()).isEqualTo(WorkOrderConstants.MENU_TEMPLATE_NAME);
        assertThat(template.getOrderNumber()).isEqualTo(3);
        assertThat(template.getIsEditable()).isFalse();

        Menu manage = savedMenus.stream()
                .filter(menu -> WorkOrderConstants.MENU_MANAGE_PARAMS.equals(menu.getParams()))
                .findFirst()
                .orElseThrow();
        assertThat(manage.getName()).isEqualTo(WorkOrderConstants.MENU_MANAGE_NAME);
        assertThat(manage.getOrderNumber()).isEqualTo(2);
        assertThat(manage.getIsEditable()).isFalse();
    }

    private DataInitiator initiator() {
        DataInitiator initiator = new DataInitiator();
        ReflectionTestUtils.setField(initiator, "menuRepository", menuRepository);
        ReflectionTestUtils.setField(initiator, "roleRepository", roleRepository);
        return initiator;
    }

    private Menu topLevelMenu(int id,
                              String name,
                              MenuType type,
                              String route,
                              int orderNumber) {
        Menu menu = new Menu()
                .setName(name)
                .setType(type)
                .setRoute(route)
                .setIsEditable(false)
                .setParentId(0)
                .setOrderNumber(orderNumber)
                .setLevel(MenuLevel.LEVEL_1);
        menu.setId(id);
        return menu;
    }

    private Menu childMenu(int id,
                           String name,
                           String params,
                           int orderNumber,
                           boolean editable,
                           int parentId) {
        Menu menu = new Menu()
                .setName(name)
                .setType(MenuType.LOW_CODE_PAGE)
                .setRoute(MenuType.LOW_CODE_PAGE.getRoute())
                .setParams(params)
                .setIsEditable(editable)
                .setParentId(parentId)
                .setOrderNumber(orderNumber)
                .setLevel(MenuLevel.LEVEL_2);
        menu.setId(id);
        return menu;
    }
}
