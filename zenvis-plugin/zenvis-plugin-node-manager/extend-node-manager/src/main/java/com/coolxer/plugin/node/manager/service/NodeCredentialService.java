package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeKeyView;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeView;
import com.coolxer.plugin.node.manager.repository.NodeCredentialRepository;
import com.coolxer.plugin.node.manager.repository.NodeRepository;
import com.coolxer.plugin.node.manager.util.Ed25519Keys;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Base64;

@Service
public class NodeCredentialService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final NodeCredentialRepository repository;
    private final NodeRepository nodes;

    public NodeCredentialService(NodeCredentialRepository repository, NodeRepository nodes) {
        this.repository = repository;
        this.nodes = nodes;
    }

    public NodeKeyView ensureFor(long nodeId) {
        NodeView node = nodes.find(nodeId);
        if (node == null) {
            throw ApiException.notFound("节点不存在");
        }
        Ed25519Keys keys = repository.signer(nodeId);
        if (keys == null) {
            keys = generate();
            repository.save(nodeId, keys);
        }
        return view(keys);
    }

    public NodeKeyView rotate(long nodeId) {
        NodeView node = nodes.find(nodeId);
        if (node == null) {
            throw ApiException.notFound("节点不存在");
        }
        Ed25519Keys keys = generate();
        repository.save(nodeId, keys);
        return view(keys);
    }

    public NodeKeyView view(long nodeId) {
        Ed25519Keys keys = repository.signer(nodeId);
        return keys == null
                ? new NodeKeyView(null, null, "1", false)
                : view(keys);
    }

    public Ed25519Keys signer(long nodeId) {
        return repository.signer(nodeId);
    }

    public String keyId(long nodeId) {
        return repository.keyId(nodeId);
    }

    public void delete(long nodeId) {
        repository.delete(nodeId);
    }

    private static Ed25519Keys generate() {
        byte[] seed = new byte[32];
        RANDOM.nextBytes(seed);
        return Ed25519Keys.fromSeedBase64(Base64.getEncoder().encodeToString(seed));
    }

    private static NodeKeyView view(Ed25519Keys keys) {
        return new NodeKeyView(keys.keyId(), keys.publicKeyBase64(), "1", true);
    }
}
