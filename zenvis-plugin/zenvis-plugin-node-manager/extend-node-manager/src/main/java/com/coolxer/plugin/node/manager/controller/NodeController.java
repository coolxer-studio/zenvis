package com.coolxer.plugin.node.manager.controller;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.api.PageData;
import com.coolxer.plugin.node.manager.api.ResponseWrap;
import com.coolxer.plugin.node.manager.model.ApiModels.IdRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeDeployView;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeKeyView;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeUpsert;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeView;
import com.coolxer.plugin.node.manager.service.AgentDeployService;
import com.coolxer.plugin.node.manager.service.AuthService;
import com.coolxer.plugin.node.manager.service.NodeCredentialService;
import com.coolxer.plugin.node.manager.service.NodeService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/nodes")
public class NodeController {

    private final NodeService service;
    private final NodeCredentialService credentials;
    private final AuthService auth;
    private final AgentDeployService deploy;

    public NodeController(NodeService service, NodeCredentialService credentials, AuthService auth,
                          AgentDeployService deploy) {
        this.service = service;
        this.credentials = credentials;
        this.auth = auth;
        this.deploy = deploy;
    }

    @GetMapping
    public ResponseWrap<PageData<NodeView>> list(
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "per_page", defaultValue = "20") int perPage,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "group_id", required = false) Long groupId,
            @RequestParam(value = "tag_ids", required = false) String tagIds,
            @RequestParam(value = "enabled", required = false) Boolean enabled) {
        return ResponseWrap.success(service.list(keyword, status, groupId, parseTagIds(tagIds),
                enabled, page, perPage));
    }

    @GetMapping("/{id}/key")
    public ResponseWrap<NodeKeyView> key(@PathVariable("id") long id) {
        return ResponseWrap.success(credentials.view(id));
    }

    @GetMapping("/{id}/deploy-commands")
    public ResponseWrap<NodeDeployView> deployCommands(@PathVariable("id") long id,
                                                       HttpServletRequest httpRequest) {
        return ResponseWrap.success(deploy.view(id, httpRequest));
    }

    @PostMapping("/{id}/key/rotate")
    public ResponseWrap<NodeKeyView> rotateKey(@PathVariable("id") long id, HttpServletRequest httpRequest) {
        auth.requireWrite(httpRequest);
        NodeKeyView result = credentials.rotate(id);
        return ResponseWrap.success("节点签名密钥已重新生成，请先更新 Agent 的 platform_public_keys", result);
    }

    @GetMapping("/{id}")
    public ResponseWrap<NodeView> detail(@PathVariable("id") long id) {
        return ResponseWrap.success(service.detail(id));
    }

    @GetMapping("/options")
    public ResponseWrap<java.util.List<Map<String, Object>>> options() {
        java.util.List<Map<String, Object>> result = new java.util.ArrayList<>();
        for (NodeView node : service.list(null, null, null, null, true, 1, 500).items()) {
            Map<String, Object> item = new java.util.LinkedHashMap<>();
            item.put("id", node.id());
            item.put("name", node.name());
            item.put("agent_id", node.agentId());
            item.put("status", node.status());
            result.add(item);
        }
        return ResponseWrap.success(result);
    }

    @PostMapping("/create")
    public ResponseWrap<NodeView> create(@RequestBody(required = false) NodeUpsert request,
                                         HttpServletRequest httpRequest) {
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        return ResponseWrap.success("节点创建成功",
                service.create(request, operator, auth.sourceIp(httpRequest)));
    }

    @PostMapping("/update")
    public ResponseWrap<NodeView> update(@RequestBody(required = false) NodeUpsert request,
                                         HttpServletRequest httpRequest) {
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        return ResponseWrap.success("节点更新成功",
                service.update(request, operator, auth.sourceIp(httpRequest)));
    }

    @PostMapping("/delete")
    public ResponseWrap<Object> delete(@RequestBody(required = false) IdRequest request,
                                       HttpServletRequest httpRequest) {
        if (request == null) {
            throw ApiException.badRequest("id 不能为空");
        }
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        service.delete(request.id(), operator, auth.sourceIp(httpRequest));
        return ResponseWrap.success("节点已删除", null);
    }

    @PostMapping("/test")
    public ResponseWrap<Map<String, Object>> test(@RequestBody(required = false) IdRequest request,
                                                  HttpServletRequest httpRequest) {
        if (request == null) {
            throw ApiException.badRequest("id 不能为空");
        }
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        return ResponseWrap.success(service.test(request.id(), operator, auth.sourceIp(httpRequest)));
    }

    @PostMapping("/refresh")
    public ResponseWrap<NodeView> refresh(@RequestBody(required = false) IdRequest request,
                                          HttpServletRequest httpRequest) {
        if (request == null) {
            throw ApiException.badRequest("id 不能为空");
        }
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        return ResponseWrap.success("节点状态已刷新",
                service.refresh(request.id(), operator, auth.sourceIp(httpRequest)));
    }

    private static List<Long> parseTagIds(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (String value : raw.split(",")) {
            String token = value.trim();
            if (token.isEmpty()) {
                continue;
            }
            try {
                long id = Long.parseLong(token);
                if (id > 0) {
                    ids.add(id);
                }
            } catch (NumberFormatException ignored) {
                continue;
            }
        }
        return new ArrayList<>(ids);
    }
}
