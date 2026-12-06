package com.coolxer.plugin.node.manager.controller;

import com.coolxer.plugin.node.manager.api.ResponseWrap;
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

    @GetMapping
    public ResponseWrap<List<GroupView>> list() {
        return ResponseWrap.success(repository.flat());
    }

    @PostMapping("/create")
    public ResponseWrap<GroupView> create(@RequestBody(required = false) GroupUpsert request,
                                          HttpServletRequest httpRequest) {
        auth.requireWrite(httpRequest);
        long id = repository.create(request);
        return ResponseWrap.success("组别创建成功", repository.find(id));
    }

}
