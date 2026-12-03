package com.example.soulrevive;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.*;

public final class SoulRevive extends JavaPlugin implements Listener {
    private final Map<UUID, Integer> deaths = new HashMap<>();
    private final Set<UUID> waiting = new HashSet<>();
    private final Map<UUID, Location> deathLocations = new HashMap<>();
    private final Set<UUID> processing = new HashSet<>();

    @Override public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        new BukkitRunnable() {
            @Override public void run() { scanSoulFires(); }
        }.runTaskTimer(this, 2L, 2L);
        getLogger().info("SoulRevive enabled.");
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        UUID id = player.getUniqueId();
        int count = deaths.getOrDefault(id, 0) + 1;
        deaths.put(id, count);
        Location loc = player.getLocation().clone();
        deathLocations.put(id, loc);

        if (getConfig().getBoolean("auto-drop-player-head", true)) {
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            if (meta != null) {
                meta.setOwningPlayer(player);
                head.setItemMeta(meta);
                loc.getWorld().dropItemNaturally(loc, head);
            }
        }

        if (count >= 3 && getConfig().getBoolean("permanent-ban-on-third-death", true)) {
            waiting.remove(id);
            processing.remove(id);
            Bukkit.getScheduler().runTask(this, () -> {
                Bukkit.getBanList(BanList.Type.NAME).addBan(
                    player.getName(), "Died for the third time.", null, "SoulRevive");
                player.kickPlayer(ChatColor.RED + "You died three times. You are permanently banned.");
            });
            return;
        }

        waiting.add(id);
        player.sendMessage(ChatColor.AQUA + "You are out! Your team must revive you at blue soul fire.");
        player.sendMessage(ChatColor.YELLOW + (count == 1
            ? "Required: your player head + 1 Heavy Core."
            : "Required: your player head + 1 Netherite Block."));
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (!waiting.contains(id)) return;
        Location death = deathLocations.get(id);
        if (death != null && death.getWorld() != null) event.setRespawnLocation(death);
        Bukkit.getScheduler().runTask(this, () -> {
            Player p = event.getPlayer();
            if (!p.isOnline() || !waiting.contains(id)) return;
            if (getConfig().getBoolean("spectator-on-death", true)) p.setGameMode(GameMode.SPECTATOR);
        });
    }

    private void scanSoulFires() {
        if (waiting.isEmpty()) return;
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (!(entity instanceof Item item) || !item.isValid()) continue;
                Location fire = findSoulFire(item.getLocation());
                if (fire == null) continue;

                ItemStack stack = item.getItemStack();
                if (stack.getType() != Material.PLAYER_HEAD) continue;
                UUID owner = getHeadOwner(stack);
                if (owner == null || !waiting.contains(owner) || processing.contains(owner)) continue;

                int required = deaths.getOrDefault(owner, 0) == 1
                    ? Material.HEAVY_CORE.ordinal() : Material.NETHERITE_BLOCK.ordinal();
                Item partner = findOffering(world, fire, Material.values()[required], item.getUniqueId());
                if (partner == null) continue;

                Player dead = Bukkit.getPlayer(owner);
                if (dead == null || !dead.isOnline()) continue;

                processing.add(owner);
                consumeOne(item);
                consumeOne(partner);
                revive(dead, fire);
            }
        }
    }

    private Location findSoulFire(Location itemLoc) {
        World w = itemLoc.getWorld();
        if (w == null) return null;
        int bx = itemLoc.getBlockX(), by = itemLoc.getBlockY(), bz = itemLoc.getBlockZ();
        for (int y = by - 1; y <= by + 1; y++) {
            Block b = w.getBlockAt(bx, y, bz);
            if (b.getType() == Material.SOUL_FIRE) return b.getLocation();
        }
        return null;
    }

    private Item findOffering(World world, Location fire, Material material, UUID except) {
        for (Entity e : world.getNearbyEntities(fire.clone().add(0.5, 0.5, 0.5), 1.25, 1.25, 1.25)) {
            if (!(e instanceof Item item) || item.getUniqueId().equals(except)) continue;
            if (item.getItemStack().getType() == material && item.isValid()) return item;
        }
        return null;
    }

    private UUID getHeadOwner(ItemStack stack) {
        if (!(stack.getItemMeta() instanceof SkullMeta meta)) return null;
        OfflinePlayer owner = meta.getOwningPlayer();
        return owner == null ? null : owner.getUniqueId();
    }

    private void consumeOne(Item item) {
        ItemStack stack = item.getItemStack();
        if (stack.getAmount() <= 1) item.remove();
        else { stack.setAmount(stack.getAmount() - 1); item.setItemStack(stack); }
    }

    private void revive(Player player, Location fire) {
        UUID id = player.getUniqueId();
        Location spawn = fire.clone().add(0.5, 1.0, 0.5);
        spawn.setYaw(player.getLocation().getYaw());
        spawn.setPitch(0);
        fire.getWorld().strikeLightningEffect(fire.clone().add(0.5, 0, 0.5));
        Bukkit.getScheduler().runTask(this, () -> {
            if (!player.isOnline()) { processing.remove(id); return; }
            player.setGameMode(GameMode.SURVIVAL);
            player.teleport(spawn);
            player.setHealth(player.getMaxHealth());
            player.setFoodLevel(20);
            player.setFireTicks(0);
            waiting.remove(id);
            processing.remove(id);
            int used = deaths.getOrDefault(id, 1);
            player.sendMessage(ChatColor.GREEN + "You have been revived! Deaths: " + used + "/2.");
            if (used == 1) player.sendMessage(ChatColor.YELLOW + "Your next death requires a Netherite Block + your head.");
        });
    }
}