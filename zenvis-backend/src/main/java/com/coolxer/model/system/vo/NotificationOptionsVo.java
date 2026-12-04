package com.coolxer.model.system.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 低代码下拉选项响应。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NotificationOptionsVo<T> {

    private List<T> options;
}
