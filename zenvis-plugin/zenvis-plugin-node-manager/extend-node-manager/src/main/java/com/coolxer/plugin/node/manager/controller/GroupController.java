package com.coolxer.plugin.node.manager.controller;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.api.ResponseWrap;
import com.coolxer.plugin.node.manager.model.ApiModels.GroupDeleteRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.GroupUpsert;
import com.coolxer.plugin.node.manager.model.ApiModels.GroupView;
import com.coolxer.plugin.node.manager.repository.GroupRepository;
import com.coolxer.plugin.node.manager.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/groups")
public class GroupController {

    private final GroupRepository repository;
    private final AuthService auth;

    public GroupController(GroupRepository repository, AuthService auth) {
        this.repository = repository;
        this.auth = auth;
    }

    @GetMapping("/tree")
    public ResponseWrap<List<GroupView>> tree() {
        return ResponseWrap.success(repository.tree());
    }

    @PostMapping("/create")
    public ResponseWrap<GroupView> create(@RequestBody(required = false) GroupUpsert request,
                                          HttpServletRequest httpRequest) {
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        long id = repository.create(request);
        return ResponseWrap.success("分组创建成功", repository.find(id));
    }

    @PostMapping("/update")
    public ResponseWrap<GroupView> update(@RequestBody(required = false) GroupUpsert request,
                                          HttpServletRequest httpRequest) {
        if (request == null || request.id() == null) {
            throw ApiException.badRequest("id 不能为空");
        }
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        repository.update(request.id(), request);
        return ResponseWrap.success("分组更新成功", repository.find(request.id()));
    }

    @PostMapping("/delete")
    public ResponseWrap<Object> delete(@RequestBody(required = false) GroupDeleteRequest request,
                                       HttpServletRequest httpRequest) {
        if (request == null) {
            throw ApiException.badRequest("id 不能为空");
        }
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        repository.delete(request.id(), request.moveToGroupId());
        return ResponseWrap.success("分组已删除", null);
    }
}
