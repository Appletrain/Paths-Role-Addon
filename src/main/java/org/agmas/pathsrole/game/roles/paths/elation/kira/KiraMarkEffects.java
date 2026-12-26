package org.agmas.pathsrole.game.roles.paths.elation.kira;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 标记的附加效果由服务器线程维护。语音线程只读并发索引的键，不访问玩家组件或世界。 */
final class KiraMarkEffects {
    private final Map<UUID, Set<UUID>> markers = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> automaticJeb = new HashMap<>();

    void mark(UUID owner, UUID target) {
        markers.computeIfAbsent(target, ignored -> new HashSet<>()).add(owner);
    }

    boolean isMuted(UUID sender) {
        return markers.containsKey(sender);
    }

    void claimJeb(UUID owner, UUID target, boolean alreadyPresent) {
        if (!alreadyPresent || automaticJeb.containsKey(target)) {
            automaticJeb.computeIfAbsent(target, ignored -> new HashSet<>()).add(owner);
        }
    }

    void manualJebChange(UUID target) {
        automaticJeb.remove(target);
    }

    /** 仅最后一个自动施加 JEB 的标记解除时，才可移除对应修饰符。 */
    boolean release(UUID owner, UUID target) {
        Set<UUID> owners = markers.get(target);
        if (owners == null || !owners.remove(owner)) return false;
        if (owners.isEmpty()) markers.remove(target);
        Set<UUID> jeb = automaticJeb.get(target);
        if (jeb == null || !jeb.remove(owner) || !jeb.isEmpty()) return false;
        automaticJeb.remove(target);
        return true;
    }

    void clear() {
        markers.clear();
        automaticJeb.clear();
    }
}
