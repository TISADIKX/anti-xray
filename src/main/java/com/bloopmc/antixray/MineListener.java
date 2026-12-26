package com.bloopmc.antixray;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.*;

public class MineListener implements Listener {
    private static final BlockFace[] FACES = {
        BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST,
        BlockFace.WEST, BlockFace.UP, BlockFace.DOWN
    };

    private final AntiXrayPlugin plugin;
    private final SessionTracker tracker;
    private final Set<Material> ores = new HashSet<>();
    private final Set<Material> stones = new HashSet<>();

    public MineListener(AntiXrayPlugin plugin, SessionTracker tracker) {
        this.plugin = plugin;
        this.tracker = tracker;
        reloadMaterials();
    }

    public void reloadMaterials() {
        ores.clear();
        stones.clear();
        for (String s : plugin.getConfig().getStringList("detection.tracked-ores")) {
            Material m = Material.matchMaterial(s);
            if (m != null) ores.add(m);
        }
        for (String s : plugin.getConfig().getStringList("detection.stone-blocks")) {
            Material m = Material.matchMaterial(s);
            if (m != null) stones.add(m);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        SessionTracker.PlayerSession s = tracker.getOrCreate(p.getUniqueId(), p.getName());
        s.resetAllOnQuit();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        if (plugin.getConfig().getBoolean("detection.reset-on-quit", true)) {
            tracker.remove(p.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        long now = System.currentTimeMillis();
        e.getLocation().getNearbyPlayers(16).forEach(p -> {
            SessionTracker.PlayerSession s = tracker.get(p.getUniqueId());
            if (s != null) s.lastExplosionMs = now;
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (p.hasPermission("antixray.bypass")
            || p.getGameMode() == GameMode.CREATIVE
            || p.getGameMode() == GameMode.SPECTATOR) {
            return;
        }

        Block b = e.getBlock();
        Material type = b.getType();
        SessionTracker.PlayerSession s = tracker.getOrCreate(p.getUniqueId(), p.getName());

        if (stones.contains(type)) {
            updateStraightTunnel(s, b.getLocation());
            s.stoneSinceLastVein++;
            return;
        }

        if (!ores.contains(type)) return;

        long now = System.currentTimeMillis();
        long veinGap = plugin.getConfig().getLong("detection.vein-max-gap-ms", 45000L);
        double clusterRadius = plugin.getConfig().getDouble("detection.vein-cluster-radius", 3.5);

        if (isSameVein(s, b.getLocation(), type, clusterRadius, veinGap)) {
            s.lastVeinMs = now;
            return;
        }

        int maxY = plugin.getConfig().getInt("detection.max-mining-y", 62);
        long blastGrace = plugin.getConfig().getLong("detection.blast-grace-ms", 20000L);
        int minStraight = plugin.getConfig().getInt("detection.min-straight-tunnel-blocks", 6);
        int maxStone = plugin.getConfig().getInt("detection.max-stone-between-veins", 28);

        boolean step1Underground = b.getY() <= maxY;
        boolean step2StraightTunnel = s.straightRun >= minStraight;
        boolean step3VeinSkip = s.stoneSinceLastVein <= maxStone;
        boolean step4HiddenOre = !isExposedToAir(b);
        boolean step5NoBlast = (now - s.lastExplosionMs) > blastGrace;

        s.lastVeinLoc = b.getLocation();
        s.lastVeinOre = type;
        s.lastVeinMs = now;
        s.stoneSinceLastVein = 0;

        if (step1Underground && step2StraightTunnel && step3VeinSkip && step4HiddenOre && step5NoBlast) {
            s.step++;
            int needed = plugin.getConfig().getInt("detection.steps-required", 5);
            if (s.step >= needed) {
                s.resetCycle();
                plugin.handleCompletedCycle(p, s, b.getLocation());
            }
        }
    }

    private void updateStraightTunnel(SessionTracker.PlayerSession s, Location loc) {
        if (s.lastStoneLoc == null || !Objects.equals(s.lastStoneLoc.getWorld(), loc.getWorld())) {
            s.lastStoneLoc = loc;
            s.straightRun = 1;
            return;
        }
        int dx = Integer.compare(loc.getBlockX(), s.lastStoneLoc.getBlockX());
        int dz = Integer.compare(loc.getBlockZ(), s.lastStoneLoc.getBlockZ());
        double dist = loc.distance(s.lastStoneLoc);

        if (dist <= 3.0 && ((dx != 0 && dz == 0 && dx == s.lastAxisSignX) || (dz != 0 && dx == 0 && dz == s.lastAxisSignZ))) {
            s.straightRun++;
        } else if (dist <= 3.0 && (dx != 0 || dz != 0)) {
            s.lastAxisSignX = dx;
            s.lastAxisSignZ = dz;
            s.straightRun = 1;
        }
        s.lastStoneLoc = loc;
    }

    private boolean isSameVein(SessionTracker.PlayerSession s, Location loc, Material ore, double radius, long maxGapMs) {
        if (s.lastVeinLoc == null || s.lastVeinOre != ore) return false;
        if (System.currentTimeMillis() - s.lastVeinMs > maxGapMs) return false;
        if (!Objects.equals(s.lastVeinLoc.getWorld(), loc.getWorld())) return false;
        return s.lastVeinLoc.distance(loc) <= radius;
    }

    private boolean isExposedToAir(Block b) {
        for (BlockFace face : FACES) {
            Material adj = b.getRelative(face).getType();
            if (adj.isAir() || adj == Material.CAVE_AIR || adj == Material.WATER || adj == Material.LAVA) {
                return true;
            }
        }
        return false;
    }
}
