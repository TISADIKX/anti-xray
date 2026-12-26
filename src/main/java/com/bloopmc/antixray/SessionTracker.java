package com.bloopmc.antixray;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class SessionTracker {
    public static class PlayerSession {
        public final UUID uuid;
        public String name;
        public int step = 0;
        public int strikes = 0;
        public int straightRun = 0;
        public int stoneSinceLastVein = 0;
        public long lastExplosionMs = 0;
        public long lastVeinMs = 0;
        public Location lastVeinLoc = null;
        public Material lastVeinOre = null;
        public Location lastStoneLoc = null;
        public int lastAxisSignX = 0;
        public int lastAxisSignZ = 0;
        public boolean pendingBan = false;
        public BukkitTask countdownTask = null;

        public PlayerSession(UUID uuid, String name) {
            this.uuid = uuid;
            this.name = name;
        }

        public void resetCycle() {
            step = 0;
            straightRun = 0;
            stoneSinceLastVein = 0;
        }

        public void resetAllOnQuit() {
            resetCycle();
            strikes = 0;
            lastVeinLoc = null;
            lastVeinOre = null;
            lastStoneLoc = null;
            lastAxisSignX = 0;
            lastAxisSignZ = 0;
            if (countdownTask != null) {
                countdownTask.cancel();
                countdownTask = null;
            }
            pendingBan = false;
        }
    }

    private final Map<UUID, PlayerSession> sessions = new ConcurrentHashMap<>();

    public PlayerSession getOrCreate(UUID uuid, String name) {
        PlayerSession s = sessions.computeIfAbsent(uuid, k -> new PlayerSession(uuid, name));
        if (name != null) s.name = name;
        return s;
    }

    public PlayerSession get(UUID uuid) {
        return sessions.get(uuid);
    }

    public void remove(UUID uuid) {
        PlayerSession s = sessions.remove(uuid);
        if (s != null && s.countdownTask != null) {
            s.countdownTask.cancel();
        }
    }
}
