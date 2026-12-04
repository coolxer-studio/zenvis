package com.coolxer.model.system.dto;

import com.coolxer.commons.enums.NotificationChannelType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.MutablePropertyValues;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.validation.DataBinder;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationSearchBindingTest {

    @Test
    void bindsSnakeCaseQueryParameters() {
        NotificationMessageSearchDto dto = new NotificationMessageSearchDto();
        DataBinder binder = new DataBinder(dto);
        binder.setConversionService(new DefaultConversionService());
        MutablePropertyValues values = new MutablePropertyValues();
        values.add("channel_type", "WECOM");
        values.add("source_id", "5");
        values.add("is_test", "true");
        values.add("start_time", "2026-12-04 10:00:00");
        values.add("end_time", "2026-12-04 11:00:00");
        values.add("page", "2");
        values.add("per_page", "50");

        binder.bind(values);

        assertThat(dto.getChannelType()).isEqualTo(NotificationChannelType.WECOM);
        assertThat(dto.getSourceId()).isEqualTo(5);
        assertThat(dto.getIsTest()).isTrue();
        assertThat(dto.getStartTime()).isEqualTo("2026-12-04 10:00:00");
        assertThat(dto.getEndTime()).isEqualTo("2026-12-04 11:00:00");
        assertThat(dto.getPage()).isEqualTo(2);
        assertThat(dto.getPerPage()).isEqualTo(50);
    }
}
