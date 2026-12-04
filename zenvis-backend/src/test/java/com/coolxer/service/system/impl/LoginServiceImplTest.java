package com.coolxer.service.system.impl;

import com.coolxer.commons.constant.DihAccessConstants;
import com.coolxer.commons.enums.MenuType;
import com.coolxer.dao.mysql.entity.Menu;
import com.coolxer.dao.mysql.entity.Role;
import com.coolxer.dao.mysql.entity.RolePermission;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.UserRole;
import com.coolxer.dao.mysql.repository.MenuRepository;
import com.coolxer.dao.mysql.repository.RolePermissionRepository;
import com.coolxer.dao.mysql.repository.RoleRepository;
import com.coolxer.dao.mysql.repository.UserRoleRepository;
import com.coolxer.model.system.vo.LoginVo;
import com.coolxer.model.system.vo.MenuVo;
import com.coolxer.service.system.DihAccessService;
import com.coolxer.service.system.PermissionTreeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoginServiceImplTest {

    @Mock
    private UserRoleRepository userRoleRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private MenuRepository menuRepository;

    @Mock
    private RolePermissionRepository rolePermissionRepository;

    @Mock
    private PermissionTreeService permissionTreeService;

    @Mock
    private DihAccessService dihAccessService;

    private LoginServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new LoginServiceImpl();
        ReflectionTestUtils.setField(service, "userRoleRepository", userRoleRepository);
        ReflectionTestUtils.setField(service, "roleRepository", roleRepository);
        ReflectionTestUtils.setField(service, "menuRepository", menuRepository);
        ReflectionTestUtils.setField(service, "rolePermissionRepository", rolePermissionRepository);
        ReflectionTestUtils.setField(service, "permissionTreeService", permissionTreeService);
        ReflectionTestUtils.setField(service, "dihAccessService", dihAccessService);
    }

    @Test
    void buildUserInfoReturnsFeaturesAndFiltersFunctionPermissionsFromNavigationTree() {
        User user = new User();
        user.setId(7);
        user.setEmail("user@zenvis.local");
        user.setName("User");
        UserRole userRole = new UserRole().setRoleId(5);
        Role role = new Role();
        role.setId(5);
        role.setName("Analyst");
        Menu navigationMenu = new Menu()
                .setName("大屏看板")
                .setType(MenuType.BUILT_APP)
                .setRoute("dashboard");
        navigationMenu.setId(10);
        Menu dihPermission = new Menu()
                .setName(DihAccessConstants.PERMISSION_NAME)
                .setType(MenuType.FUNCTION)
                .setParams(DihAccessConstants.PERMISSION_PARAMS);
        dihPermission.setId(42);

        when(userRoleRepository.findByUserId(7)).thenReturn(userRole);
        when(rolePermissionRepository.findByRoleId(5)).thenReturn(
                List.of(new RolePermission(5, 10), new RolePermission(5, 42)));
        when(menuRepository.findByIdIn(List.of(10, 42))).thenReturn(List.of(navigationMenu, dihPermission));
        when(roleRepository.findById(5)).thenReturn(role);
        when(dihAccessService.features(user)).thenReturn(List.of(DihAccessConstants.FEATURE));
        when(permissionTreeService.getPermissionTreeFromMenu(anyList())).thenReturn(List.of());

        LoginVo loginVo = service.buildUserInfo(user);

        assertThat(loginVo.getFeatures()).containsExactly(DihAccessConstants.FEATURE);
        ArgumentCaptor<List<MenuVo>> menuCaptor = ArgumentCaptor.forClass(List.class);
        verify(permissionTreeService).getPermissionTreeFromMenu(menuCaptor.capture());
        assertThat(menuCaptor.getValue())
                .extracting(MenuVo::getName)
                .containsExactly("大屏看板");
    }
}
