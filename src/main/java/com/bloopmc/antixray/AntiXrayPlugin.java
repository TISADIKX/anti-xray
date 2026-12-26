package com.bloopmc.antixray;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;

public class AntiXrayPlugin extends JavaPlugin {
    private SessionTracker tracker;
    private MineListener listener;
    private Path playersFile;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.tracker = new SessionTracker();
        this.listener = new MineListener(this, tracker);
        String fileName = getConfig().getString("punishment.players-file", "xray_players.txt");
        this.playersFile = getDataFolder().toPath().resolve(fileName);

        getServer().getPluginManager().registerEvents(listener, this);
        getLogger().info("AntiXray enabled (5-step session mode, no engine-mode).");
    }

    public void handleCompletedCycle(Player player, SessionTracker.PlayerSession s, Location loc) {
        s.strikes++;
        int maxStrikes = getConfig().getInt("detection.strikes-for-ban", 3);
        String rawWarn = getConfig().getString("punishment.warning-message",
            "&c&l[AntiXray] &fYou are using X-Ray, stop it or you will be banned.");
        String msg = ChatColor.translateAlternateColorCodes('&', rawWarn);

        player.sendMessage(msg);
        notifyStaff(player.getName(), s.strikes, maxStrikes, loc);

        if (s.strikes >= maxStrikes) {
            recordXrayPlayer(player, loc);
            startCountdownAndBan(player, s);
        }
    }

    private void startCountdownAndBan(Player player, SessionTracker.PlayerSession s) {
        if (s.pendingBan) return;
        s.pendingBan = true;

        int seconds = getConfig().getInt("punishment.countdown-seconds", 30);
        getLogger().warning("[AntiXray] X-Ray detect successful for " + player.getName()
            + " (" + player.getUniqueId() + "). Banning in " + seconds + "s...");

        s.countdownTask = Bukkit.getScheduler().runTaskLater(this, () -> {
            s.pendingBan = false;
            s.countdownTask = null;
            if (!getConfig().getBoolean("punishment.auto-ban-enabled", true)) return;

            String cmdTemplate = getConfig().getString("punishment.essentials-ban-command", "tempban {player} 1d {reason}");
            String reason = getConfig().getString("punishment.ban-reason", "X-Ray detect successful (3/3 cycles)");
            String cmd = cmdTemplate
                .replace("{player}", player.getName())
                .replace("{reason}", reason);

            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
            getLogger().warning("[AntiXray] Executed ban command for " + player.getName() + ": " + cmd);
        }, seconds * 20L);
    }

    private void recordXrayPlayer(Player player, Location loc) {
        if (!getConfig().getBoolean("punishment.console-log", true)) return;
        String entry = String.format("[%s] %s (%s) @ %s (%d, %d, %d)%n",
            LocalDateTime.now(),
            player.getName(),
            player.getUniqueId(),
            loc.getWorld() != null ? loc.getWorld().getName() : "world",
            loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()
        );
        try {
            Files.createDirectories(playersFile.getParent());
            Files.writeString(playersFile, entry, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ex) {
            getLogger().warning("Failed to write xray_players.txt: " + ex.getMessage());
        }
    }

    private void notifyStaff(String playerName, int strikes, int maxStrikes, Location loc) {
        String alert = ChatColor.translateAlternateColorCodes('&',
            "&6[AntiXray] &e" + playerName + " &7completed 5-step cycle (&c" + strikes + "/" + maxStrikes + "&7) at "
                + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ());
        Bukkit.getConsoleSender().sendMessage(alert);
        Bukkit.getOnlinePlayers().stream()
            .filter(p -> p.hasPermission("antixray.staff"))
            .forEach(p -> p.sendMessage(alert));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("antixray") || args.length < 2) {
            sender.sendMessage("Usage: /antixray <status|reset|cancel> <player>");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage("Player not online.");
            return true;
        }
        SessionTracker.PlayerSession s = tracker.getOrCreate(target.getUniqueId(), target.getName());
        switch (args[0].toLowerCase()) {
            case "status" -> sender.sendMessage("§e" + target.getName() + " §7| Step: §f" + s.step + "/5 §7| Strikes: §c" + s.strikes + "/3 §7| PendingBan: §f" + s.pendingBan);
            case "reset" -> {
                s.resetAllOnQuit();
                sender.sendMessage("§aReset session for " + target.getName());
            }
            case "cancel" -> {
                if (s.countdownTask != null) {
                    s.countdownTask.cancel();
                    s.countdownTask = null;
                }
                s.pendingBan = false;
                sender.sendMessage("§aCancelled pending ban for " + target.getName());
            }
            default -> sender.sendMessage("Usage: /antixray <status|reset|cancel> <player>");
        }
        return true;
    }
}
