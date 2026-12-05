package com.coolxer.service.workorder;

import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.WorkOrder;
import com.coolxer.model.workorder.WorkOrderRequest;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;

class WorkOrderVisibilitySpecificationTest {

    @Test
    void allScopeForNonSuperAdminUsesRelatedSpecification() {
        User user = user(7);
        WorkOrderAccessService accessService = mock(WorkOrderAccessService.class);
        when(accessService.isSuperAdmin(user)).thenReturn(false);
        WorkOrderService service = service(accessService);
        WorkOrderRequest.Search search = new WorkOrderRequest.Search();
        search.setScope("ALL");

        Specification<WorkOrder> specification = ReflectionTestUtils.invokeMethod(
                service, "specification", user, search);
        CriteriaQuery<?> query = apply(specification);

        verify(query).subquery(Integer.class);
    }

    @Test
    void allScopeForSuperAdminUsesAllSpecification() {
        User user = user(1);
        WorkOrderAccessService accessService = mock(WorkOrderAccessService.class);
        when(accessService.isSuperAdmin(user)).thenReturn(true);
        WorkOrderService service = service(accessService);
        WorkOrderRequest.Search search = new WorkOrderRequest.Search();
        search.setScope("ALL");

        Specification<WorkOrder> specification = ReflectionTestUtils.invokeMethod(
                service, "specification", user, search);
        CriteriaQuery<?> query = apply(specification);

        verify(query, never()).subquery(any());
    }

    @Test
    void involvedScopeForNonSuperAdminUsesRelatedSpecification() {
        User user = user(7);
        WorkOrderAccessService accessService = mock(WorkOrderAccessService.class);
        when(accessService.isSuperAdmin(user)).thenReturn(false);
        WorkOrderService service = service(accessService);
        WorkOrderRequest.Search search = new WorkOrderRequest.Search();
        search.setScope("INVOLVED");

        Specification<WorkOrder> specification = ReflectionTestUtils.invokeMethod(
                service, "specification", user, search);
        CriteriaQuery<?> query = apply(specification);

        verify(query).subquery(Integer.class);
    }

    private CriteriaQuery<?> apply(Specification<WorkOrder> specification) {
        Root<WorkOrder> root = mock(Root.class, RETURNS_DEEP_STUBS);
        CriteriaQuery<?> query = mock(CriteriaQuery.class, RETURNS_DEEP_STUBS);
        CriteriaBuilder criteriaBuilder = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);

        assertThat(specification.toPredicate(root, query, criteriaBuilder)).isNotNull();
        return query;
    }

    private WorkOrderService service(WorkOrderAccessService accessService) {
        return new WorkOrderService(null, null, null, null, null, null, null,
                null, null, accessService, null, null, null);
    }

    private User user(Integer id) {
        User user = new User();
        user.setId(id);
        return user;
    }
}
