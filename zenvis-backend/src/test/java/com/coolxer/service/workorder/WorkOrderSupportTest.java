package com.coolxer.service.workorder;

import com.coolxer.commons.enums.WorkOrderEnums;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class WorkOrderSupportTest {

    @Test
    void rendersStatusLabelsByNodeType() {
        assertThat(WorkOrderSupport.statusLabel(WorkOrderEnums.Status.PENDING,
                WorkOrderEnums.NodeType.APPROVAL)).isEqualTo("待审批");
        assertThat(WorkOrderSupport.statusLabel(WorkOrderEnums.Status.PENDING,
                WorkOrderEnums.NodeType.PROCESS)).isEqualTo("待处理");
        assertThat(WorkOrderSupport.statusLabel(WorkOrderEnums.Status.PENDING,
                WorkOrderEnums.NodeType.REVIEW)).isEqualTo("待复核");
        assertThat(WorkOrderSupport.statusLabel(WorkOrderEnums.Status.COMPLETED, null))
                .isEqualTo("已完成");
        assertThat(WorkOrderSupport.statusLabel(null, null)).isEqualTo("-");
    }

    @Test
    void rendersPriorityAndVariables() {
        assertThat(WorkOrderSupport.priorityLabel("critical")).isEqualTo("紧急");
        assertThat(WorkOrderSupport.priorityLabel("unknown")).isEqualTo("unknown");
        assertThat(WorkOrderSupport.priorityLabel(null)).isEqualTo("-");

        String rendered = WorkOrderSupport.render(
                "工单 {ticket_no} 当前 {status_label}，处理人 {assignee_names}",
                Map.of("ticket_no", "WO-1", "status_label", "待审批",
                        "assignee_names", "张三、李四"));
        assertThat(rendered).isEqualTo("工单 WO-1 当前 待审批，处理人 张三、李四");
        assertThat(WorkOrderSupport.render("{missing}", Map.of())).isEmpty();
    }

    @Test
    void parsesAssigneeSelectionsAndIntegerLists() {
        Map<String, List<Integer>> selections = WorkOrderSupport.assigneeSelections(
                "{\"approve\":[1,\"2\",1],\"process\":[\"3\"]}");

        assertThat(selections).containsEntry("approve", List.of(1, 2));
        assertThat(selections).containsEntry("process", List.of(3));
        assertThat(WorkOrderSupport.integers("[1,\"2\",2]")).containsExactly(1, 2);
        assertThat(WorkOrderSupport.integers(Arrays.asList(1, "2", null))).containsExactly(1, 2);
    }

    @Test
    void parsesMapsSafely() {
        assertThat(WorkOrderSupport.map(null)).isEmpty();
        assertThat(WorkOrderSupport.maps(null)).isEmpty();
        assertThat(WorkOrderSupport.map("{\"a\":1}")).containsEntry("a", 1);
        assertThat(WorkOrderSupport.maps("[{\"a\":1}]")).hasSize(1);
    }
}
