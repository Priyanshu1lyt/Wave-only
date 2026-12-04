package com.nothearty.waterwave;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;

public final class WaterWavePlugin extends JavaPlugin implements Listener, TabExecutor {
    private static final int MAX_FLOODS = 5;
    private static final int MAX_RADIUS = 50;
    private boolean enabled;
    private int speed, radius, maxRise;
    private Material liquid;
    private final List<Flood> floods = new ArrayList<>();
    private long tick;

    private static final class Flood {
        final World world; final int cx, cz, baseY, radius; final Material liquid;
        int level = -1;
        final List<List<int[]>> layers = new ArrayList<>();
        Flood(World w, int x, int z, int y, int r, Material m) { world = w; cx = x; cz = z; baseY = y; radius = r; liquid = m; }
    }

    @Override public void onEnable() {
        saveDefaultConfig();
        load();
        getServer().getPluginManager().registerEvents(this, this);
        getCommand("waterwave").setExecutor(this);
        getCommand("waterwave").setTabCompleter(this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 1L, 1L);
    }

    @Override public void onDisable() {   // never leave flood blocks behind
        for (Flood f : floods) while (f.level >= 0) removeLayer(f);
        floods.clear();
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    private void load() {
        FileConfiguration c = getConfig();
        enabled = c.getBoolean("enabled", true);
        speed = clamp(c.getInt("speed", 2), 1, 20);
        radius = clamp(c.getInt("radius", 12), 2, MAX_RADIUS);
        maxRise = clamp(c.getInt("max-rise", 20), 1, 100);
        liquid = "LAVA".equalsIgnoreCase(c.getString("type", "WATER")) ? Material.LAVA : Material.WATER;
    }

    private void save() {
        getConfig().set("enabled", enabled);
        getConfig().set("speed", speed);
        getConfig().set("radius", radius);
        getConfig().set("type", liquid.name());
        saveConfig();
    }

    @EventHandler
    public void onBucket(PlayerBucketEmptyEvent e) {
        if (!enabled || !e.getPlayer().hasPermission("waterwave.use")) return;
        Material b = e.getBucket();
        if (b != Material.WATER_BUCKET && b != Material.LAVA_BUCKET) return;
        if (floods.size() >= MAX_FLOODS) { e.getPlayer().sendMessage("Too many active floods."); return; }
        Block bl = e.getBlock();
        floods.add(new Flood(bl.getWorld(), bl.getX(), bl.getZ(), bl.getY(), radius, liquid));
    }

    private void tick() {
        tick++;
        if (tick % Math.max(1, 20 / speed) != 0) return;
        for (Iterator<Flood> it = floods.iterator(); it.hasNext(); ) {
            Flood f = it.next();
            if (!enabled) {                       // OFF: drain from the top down
                if (f.level < 0) { it.remove(); continue; }
                removeLayer(f);
            } else if (f.level < maxRise) {       // ON: rise one layer
                addLayer(f);
            }
        }
    }

    private void addLayer(Flood f) {
        f.level++;
        int y = f.baseY + f.level;
        List<int[]> placed = new ArrayList<>();
        if (y < f.world.getMaxHeight()) {
            for (int dx = -f.radius; dx <= f.radius; dx++)
                for (int dz = -f.radius; dz <= f.radius; dz++) {
                    if (dx * dx + dz * dz > f.radius * f.radius) continue;
                    Block b = f.world.getBlockAt(f.cx + dx, y, f.cz + dz);
                    if (b.getType().isAir()) {
                        b.setType(f.liquid, false);   // false = no physics, avoids lag
                        placed.add(new int[]{b.getX(), b.getY(), b.getZ()});
                    }
                }
        }
        f.layers.add(placed);
    }

    private void removeLayer(Flood f) {
        List<int[]> layer = f.layers.remove(f.layers.size() - 1);
        for (int[] p : layer) {
            Block b = f.world.getBlockAt(p[0], p[1], p[2]);
            if (b.getType() == f.liquid) b.setType(Material.AIR, false);
        }
        f.level--;
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String l, String[] a) {
        if (!s.hasPermission("waterwave.use")) { s.sendMessage("No permission."); return true; }
        String usage = "/ww on | off | status | speed <1-20> | range <2-50> | type <water|lava>";
        if (a.length == 0) { s.sendMessage(usage); return true; }
        switch (a[0].toLowerCase()) {
            case "on" -> { enabled = true; save(); s.sendMessage("WaterWave ON"); }
            case "off" -> { enabled = false; save(); s.sendMessage("WaterWave OFF: flood is draining."); }
            case "status" -> s.sendMessage("enabled=" + enabled + ", speed=" + speed + ", range=" + radius + ", type=" + liquid
                + ", active floods=" + floods.size());
            case "speed" -> {
                try { speed = clamp(Integer.parseInt(a[1]), 1, 20); save(); s.sendMessage("Speed = " + speed); }
                catch (RuntimeException ex) { s.sendMessage("Use: /ww speed <1-20>"); }
            }
            case "range" -> {
                try { radius = clamp(Integer.parseInt(a[1]), 2, MAX_RADIUS); save(); s.sendMessage("Range = " + radius + " blocks (applies to the next flood you start)"); }
                catch (RuntimeException ex) { s.sendMessage("Use: /ww range <2-" + MAX_RADIUS + ">"); }
            }
            case "type" -> {
                if (a.length < 2) { s.sendMessage("Use: /ww type <water|lava>"); break; }
                if (a[1].equalsIgnoreCase("water")) liquid = Material.WATER;
                else if (a[1].equalsIgnoreCase("lava")) liquid = Material.LAVA;
                else { s.sendMessage("Use: /ww type <water|lava>"); break; }
                save(); s.sendMessage("Flood type = " + liquid);
            }
            default -> s.sendMessage(usage);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        if (a.length == 1) return List.of("on", "off", "status", "speed", "range", "type");
        if (a.length == 2 && a[0].equalsIgnoreCase("type")) return List.of("water", "lava");
        return List.of();
    }
    }
