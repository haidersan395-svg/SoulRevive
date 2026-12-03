package com.nitozs0.soulrevive;

import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.VillagerAcquireTradeEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.*;

public final class SoulRevive extends JavaPlugin implements Listener {
    private final Map<UUID, Location> pendingPlayers = new HashMap<>();
    private final Map<UUID, Integer> deaths = new HashMap<>();
    private final Map<UUID, UUID> itemThrowers = new HashMap<>();
    private final Set<UUID> handledDeaths = new HashSet<>();

    // Team data is stored independently in this plugin's teams.yml.
    private final Map<String, SoulTeam> teams = new HashMap<>();
    private final Map<UUID, String> playerTeams = new HashMap<>();
    private final Map<UUID, String> pendingInvites = new HashMap<>();
    private final Set<UUID> createBlocked = new HashSet<>();
    private final Set<UUID> chatMuted = new HashSet<>();
    private final Set<UUID> hiddenTargets = new HashSet<>();
    private boolean teamCreationPrivate = false;

    private BukkitTask scanTask;
    private org.bukkit.configuration.file.FileConfiguration teamsConfig;
    private java.io.File teamsFile;

    private static final String[] COLORS = {
            "black", "dark_blue", "dark_green", "dark_aqua", "dark_red",
            "dark_purple", "gold", "gray", "dark_gray", "blue", "green",
            "aqua", "red", "light_purple", "yellow", "white"
    };

    private static final class SoulTeam {
        String name;
        String color;
        UUID owner;
        final Set<UUID> members = new HashSet<>();
        final Set<UUID> banned = new HashSet<>();
        SoulTeam(String name, String color, UUID owner) {
            this.name = name; this.color = color; this.owner = owner;
            members.add(owner);
        }
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadDeaths();
        loadTeams();
        getServer().getPluginManager().registerEvents(this, this);
        scanTask = Bukkit.getScheduler().runTaskTimer(this, this::scanSoulFires, 5L, 5L);
        applyAllTeamTags();
        Bukkit.getScheduler().runTask(this, this::makeLoadedVillagerTradesUnlimited);
        getLogger().info("");
        getLogger().info("\u001B[32m███╗   ██╗██╗████████╗ ██████╗ ███████╗");
        getLogger().info("\u001B[32m████╗  ██║██║╚══██╔══╝██╔═══██╗██╔════╝");
        getLogger().info("\u001B[32m██╔██╗ ██║██║   ██║   ██║   ██║███████╗");
        getLogger().info("\u001B[32m██║╚██╗██║██║   ██║   ██║   ██║╚════██║");
        getLogger().info("\u001B[32m██║ ╚████║██║   ██║   ╚██████╔╝███████║");
        getLogger().info("\u001B[32m╚═╝  ╚═══╝╚═╝   ╚═╝    ╚═════╝ ╚══════╝");
        getLogger().info("\u001B[32mSoulRevive + Teams | Author: _Nitozs0\u001B[0m");
        getLogger().info("");
    }

    @Override
    public void onDisable() {
        if (scanTask != null) scanTask.cancel();
        saveDeaths();
        saveTeams();
    }


    // Villager trades never run out: give every recipe the maximum possible use count.
    private void makeUnlimited(MerchantRecipe recipe) {
        recipe.setMaxUses(Integer.MAX_VALUE);
    }

    private void makeLoadedVillagerTradesUnlimited() {
        for (World world : Bukkit.getWorlds()) {
            for (Villager villager : world.getEntitiesByClass(Villager.class)) {
                List<MerchantRecipe> recipes = new ArrayList<>(villager.getRecipes());
                boolean changed = false;
                for (MerchantRecipe recipe : recipes) {
                    if (recipe.getMaxUses() != Integer.MAX_VALUE) {
                        makeUnlimited(recipe);
                        changed = true;
                    }
                }
                if (changed) villager.setRecipes(recipes);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onVillagerAcquireTrade(VillagerAcquireTradeEvent event) {
        MerchantRecipe recipe = event.getRecipe();
        makeUnlimited(recipe);
        event.setRecipe(recipe);
    }

    private void loadDeaths() {
        if (!getConfig().isConfigurationSection("players")) return;
        for (String key : getConfig().getConfigurationSection("players").getKeys(false)) {
            try { deaths.put(UUID.fromString(key), getConfig().getInt("players." + key + ".deaths", 0)); }
            catch (IllegalArgumentException ignored) { getLogger().warning("Invalid UUID: " + key); }
        }
    }

    private void saveDeaths() {
        for (Map.Entry<UUID, Integer> e : deaths.entrySet())
            getConfig().set("players." + e.getKey() + ".deaths", e.getValue());
        saveConfig();
    }

    private void loadTeams() {
        teamsFile = new java.io.File(getDataFolder(), "teams.yml");
        if (!teamsFile.exists()) {
            try { getDataFolder().mkdirs(); teamsFile.createNewFile(); }
            catch (Exception ex) { getLogger().severe("Could not create teams.yml: " + ex.getMessage()); }
        }
        teamsConfig = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(teamsFile);
        teamCreationPrivate = teamsConfig.getBoolean("private", false);
        for (String id : teamsConfig.getStringList("blocked-creators")) try { createBlocked.add(UUID.fromString(id)); } catch (Exception ignored) {}
        for (String id : teamsConfig.getStringList("chat-muted")) try { chatMuted.add(UUID.fromString(id)); } catch (Exception ignored) {}
        for (String id : teamsConfig.getStringList("hidden-targets")) try { hiddenTargets.add(UUID.fromString(id)); } catch (Exception ignored) {}
        if (!teamsConfig.isConfigurationSection("teams")) return;
        for (String key : teamsConfig.getConfigurationSection("teams").getKeys(false)) {
            String path = "teams." + key + ".";
            try {
                UUID owner = UUID.fromString(teamsConfig.getString(path + "owner"));
                SoulTeam t = new SoulTeam(teamsConfig.getString(path + "name", key),
                        teamsConfig.getString(path + "color", "green"), owner);
                for (String id : teamsConfig.getStringList(path + "members")) t.members.add(UUID.fromString(id));
                for (String id : teamsConfig.getStringList(path + "banned")) t.banned.add(UUID.fromString(id));
                teams.put(key.toLowerCase(Locale.ROOT), t);
                for (UUID member : t.members) playerTeams.put(member, key.toLowerCase(Locale.ROOT));
            } catch (Exception ex) { getLogger().warning("Skipped invalid team: " + key); }
        }
    }

    private void saveTeams() {
        if (teamsConfig == null) return;
        teamsConfig.set("private", teamCreationPrivate);
        teamsConfig.set("blocked-creators", uuidStrings(createBlocked));
        teamsConfig.set("chat-muted", uuidStrings(chatMuted));
        teamsConfig.set("hidden-targets", uuidStrings(hiddenTargets));
        teamsConfig.set("teams", null);
        for (Map.Entry<String, SoulTeam> e : teams.entrySet()) {
            SoulTeam t = e.getValue();
            String p = "teams." + e.getKey() + ".";
            teamsConfig.set(p + "name", t.name);
            teamsConfig.set(p + "color", t.color);
            teamsConfig.set(p + "owner", t.owner.toString());
            teamsConfig.set(p + "members", uuidStrings(t.members));
            teamsConfig.set(p + "banned", uuidStrings(t.banned));
        }
        try { teamsConfig.save(teamsFile); }
        catch (Exception ex) { getLogger().severe("Could not save teams.yml: " + ex.getMessage()); }
    }

    private List<String> uuidStrings(Collection<UUID> ids) {
        List<String> out = new ArrayList<>();
        for (UUID id : ids) out.add(id.toString());
        return out;
    }

    private String key(String name) { return name.toLowerCase(Locale.ROOT); }
    private SoulTeam teamOf(UUID id) {
        String k = playerTeams.get(id);
        return k == null ? null : teams.get(k);
    }
    private boolean isOwner(Player p, SoulTeam t) { return t != null && t.owner.equals(p.getUniqueId()); }
    private String colored(String color) {
        try { return ChatColor.valueOf(color.toUpperCase(Locale.ROOT)).toString(); }
        catch (Exception ex) { return ChatColor.GREEN.toString(); }
    }
    private void msg(CommandSender s, String m) { s.sendMessage("§aSoulRevive §8» §f" + m); }
    private void refreshTeam(SoulTeam t) {
        if (t == null) return;
        // Bukkit's internal name-tag team is used only to render the prefix; no scoreboard plugin/objective is needed.
        Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        String internal = "sr_" + Integer.toHexString(key(t.name).hashCode());
        Team tag = board.getTeam(internal);
        if (tag == null) tag = board.registerNewTeam(internal);
        tag.setPrefix(colored(t.color) + "[" + t.name + "] §r");
        tag.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.ALWAYS);
        for (String entry : new HashSet<>(tag.getEntries())) tag.removeEntry(entry);
        for (UUID id : t.members) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(id);
            tag.addEntry(op.getName() == null ? id.toString() : op.getName());
            Player online = Bukkit.getPlayer(id);
            if (online != null) {
                online.setDisplayName(colored(t.color) + "[" + t.name + "] §r" + online.getName());
                online.setPlayerListName(colored(t.color) + "[" + t.name + "] §r" + online.getName());
            }
        }
    }
    private void applyAllTeamTags() { for (SoulTeam t : teams.values()) refreshTeam(t); }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        SoulTeam t = teamOf(p.getUniqueId());
        if (t != null) refreshTeam(t);
        for (UUID targetId : hiddenTargets) {
            Player target = Bukkit.getPlayer(targetId);
            if (target != null && !target.equals(p)) p.hidePlayer(this, target);
        }
        for (UUID viewerId : hiddenTargets) {
            Player viewer = Bukkit.getPlayer(viewerId);
            if (viewer != null && !viewer.equals(p)) viewer.hidePlayer(this, p);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        p.setDisplayName(p.getName());
        p.setPlayerListName(p.getName());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        UUID id = player.getUniqueId();
        int count = deaths.getOrDefault(id, 0) + 1;
        deaths.put(id, count);
        saveDeaths();
        if (count >= 3) {
            pendingPlayers.remove(id);
            Bukkit.getBanList(BanList.Type.NAME).addBan(player.getName(),
                    "You died for the third time. SoulRevive limit reached.", null, "SoulRevive");
            Bukkit.getScheduler().runTask(this, () -> player.kickPlayer("§cYou used all your lives. You are banned."));
            event.setDeathMessage("§c" + player.getName() + " used all their lives and was banned.");
            return;
        }
        pendingPlayers.put(id, player.getLocation().clone());
        handledDeaths.add(id);
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        if (meta != null) { meta.setOwningPlayer(player); meta.setDisplayName("§b" + player.getName() + "'s Soul"); head.setItemMeta(meta); }
        event.getDrops().add(head);
        player.sendMessage("§bSoulRevive §7» §fYou are waiting in Spectator mode.");
        player.sendMessage(count == 1
                ? "§eTeam: throw your head + §6Heavy Core §einto Soul Fire."
                : "§eTeam: throw your head + §8Netherite Block §einto Soul Fire.");
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (!handledDeaths.contains(id)) return;
        Location loc = pendingPlayers.get(id);
        if (loc != null) event.setRespawnLocation(loc);
        Bukkit.getScheduler().runTask(this, () -> {
            Player p = event.getPlayer();
            if (p.isOnline() && pendingPlayers.containsKey(id)) p.setGameMode(GameMode.SPECTATOR);
            handledDeaths.remove(id);
        });
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        itemThrowers.put(event.getItemDrop().getUniqueId(), event.getPlayer().getUniqueId());
    }

    private void scanSoulFires() {
        for (World world : Bukkit.getWorlds()) {
            for (Item item : world.getEntitiesByClass(Item.class)) {
                if (!item.isValid() || item.isDead()) continue;
                Location fire = findNearbySoulFire(item.getLocation());
                if (fire == null) continue;
                Item head = null, ingredient = null;
                UUID targetId = null;
                for (Entity ent : world.getNearbyEntities(item.getLocation(), 1.4, 1.4, 1.4)) {
                    if (!(ent instanceof Item it) || !it.isValid() || it.isDead()) continue;
                    ItemStack stack = it.getItemStack();
                    if (stack.getType() != Material.PLAYER_HEAD || !(stack.getItemMeta() instanceof SkullMeta skull)) continue;
                    OfflinePlayer owner = skull.getOwningPlayer();
                    if (owner == null || !pendingPlayers.containsKey(owner.getUniqueId())) continue;
                    UUID thrower = itemThrowers.get(it.getUniqueId());
                    if (thrower == null || !canRevive(thrower, owner.getUniqueId())) continue;
                    targetId = owner.getUniqueId(); head = it; break;
                }
                if (targetId == null || head == null) continue;
                Material required = deaths.getOrDefault(targetId, 0) == 1 ? Material.HEAVY_CORE : Material.NETHERITE_BLOCK;
                for (Entity ent : world.getNearbyEntities(fire, 1.4, 1.4, 1.4)) {
                    if (!(ent instanceof Item it) || it.equals(head) || !it.isValid() || it.isDead()) continue;
                    UUID thrower = itemThrowers.get(it.getUniqueId());
                    if (thrower == null || !canRevive(thrower, targetId)) continue;
                    if (it.getItemStack().getType() == required) { ingredient = it; break; }
                }
                if (ingredient != null) completeRevival(targetId, fire, head, ingredient);
            }
        }
        itemThrowers.keySet().removeIf(id -> {
            for (World w : Bukkit.getWorlds()) if (w.getEntity(id) != null) return false;
            return true;
        });
    }

    private boolean canRevive(UUID helperId, UUID targetId) {
        if (helperId.equals(targetId)) return false;
        Player helper = Bukkit.getPlayer(helperId);
        Player target = Bukkit.getPlayer(targetId);
        if (helper == null || target == null) return false;
        if (helper.isOp()) return true;
        SoulTeam t = teamOf(targetId);
        return t != null && teamOf(helperId) == t;
    }

    private Location findNearbySoulFire(Location loc) {
        World w = loc.getWorld();
        if (w == null) return null;
        for (int x = loc.getBlockX()-1; x <= loc.getBlockX()+1; x++)
            for (int y = loc.getBlockY()-1; y <= loc.getBlockY()+1; y++)
                for (int z = loc.getBlockZ()-1; z <= loc.getBlockZ()+1; z++) {
                    Block b = w.getBlockAt(x,y,z);
                    if (b.getType() == Material.SOUL_FIRE) {
                        Material below = b.getRelative(0,-1,0).getType();
                        if (below == Material.SOUL_SAND || below == Material.SOUL_SOIL)
                            return b.getLocation().add(0.5,0,0.5);
                    }
                }
        return null;
    }

    private void completeRevival(UUID id, Location fire, Item head, Item ingredient) {
        Player p = Bukkit.getPlayer(id);
        if (p == null || !p.isOnline() || !pendingPlayers.containsKey(id)) return;
        head.remove();
        ItemStack stack = ingredient.getItemStack();
        if (stack.getAmount() > 1) { stack.setAmount(stack.getAmount()-1); ingredient.setItemStack(stack); }
        else ingredient.remove();
        itemThrowers.remove(head.getUniqueId());
        if (ingredient.isDead()) itemThrowers.remove(ingredient.getUniqueId());
        pendingPlayers.remove(id);
        Location spawn = fire.clone().add(0,1,0);
        spawn.setYaw(p.getLocation().getYaw()); spawn.setPitch(p.getLocation().getPitch());
        p.setGameMode(GameMode.SURVIVAL);
        p.teleport(spawn);
        fire.getWorld().strikeLightningEffect(fire);
        p.setHealth(Math.max(1.0, p.getMaxHealth()));
        p.setFoodLevel(20); p.setSaturation(5); p.setFallDistance(0);
        Bukkit.broadcastMessage("§bSoulRevive §7» §a" + p.getName() + " has been revived!");
    }

    @EventHandler
    public void onTeamChat(AsyncPlayerChatEvent event) {
        Player p = event.getPlayer();
        SoulTeam t = teamOf(p.getUniqueId());
        if (t == null) return;
        if (chatMuted.contains(p.getUniqueId())) {
            event.setCancelled(true);
            p.sendMessage("§cYou are muted from team chat.");
            return;
        }
        if (!p.hasMetadata("soul_team_chat")) return;
        event.setCancelled(true);
        String message = event.getMessage();
        for (UUID id : t.members) {
            Player member = Bukkit.getPlayer(id);
            if (member != null) member.sendMessage("§8[§b" + t.name + "§8] §f" + p.getName() + "§7: §f" + message);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("soul")) {
            if (!sender.hasPermission("soulrevive.admin")) { msg(sender, "§cNo permission."); return true; }
            if (args.length != 2 || !args[0].equalsIgnoreCase("reset")) { msg(sender, "§eUsage: /soul reset <player|@a>"); return true; }
            if (args[1].equalsIgnoreCase("@a")) {
                Set<UUID> allIds = new HashSet<>(deaths.keySet());
                if (getConfig().isConfigurationSection("players")) {
                    for (String uuid : getConfig().getConfigurationSection("players").getKeys(false)) {
                        try { allIds.add(UUID.fromString(uuid)); } catch (IllegalArgumentException ignored) {}
                    }
                }
                for (Player online : Bukkit.getOnlinePlayers()) allIds.add(online.getUniqueId());

                for (UUID id : allIds) {
                    deaths.remove(id);
                    pendingPlayers.remove(id);
                    handledDeaths.remove(id);
                    getConfig().set("players." + id + ".deaths", 0);
                    OfflinePlayer offline = Bukkit.getOfflinePlayer(id);
                    if (offline.getName() != null) Bukkit.getBanList(BanList.Type.NAME).pardon(offline.getName());
                    Player online = Bukkit.getPlayer(id);
                    if (online != null) {
                        if (online.getGameMode() == GameMode.SPECTATOR) online.setGameMode(GameMode.SURVIVAL);
                        online.sendMessage("§aYour SoulRevive death count has been reset.");
                    }
                }
                saveConfig();
                msg(sender, "§aSoulRevive death counts reset for all known players (@a).");
                return true;
            }

            OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
            UUID id = target.getUniqueId();
            deaths.remove(id);
            pendingPlayers.remove(id);
            handledDeaths.remove(id);
            getConfig().set("players." + id + ".deaths", 0);
            if (target.getName() != null) Bukkit.getBanList(BanList.Type.NAME).pardon(target.getName());
            saveConfig();
            msg(sender, "§aDeath count reset for " + args[1] + ".");
            Player online = Bukkit.getPlayer(id);
            if (online != null) {
                online.sendMessage("§aYour SoulRevive deaths have been reset.");
                if (online.getGameMode() == GameMode.SPECTATOR) online.setGameMode(GameMode.SURVIVAL);
            }
            return true;
        }
        if (command.getName().equalsIgnoreCase("leave")) {
            if (!(sender instanceof Player player)) { msg(sender, "§cThis command requires a player."); return true; }
            SoulTeam ownTeam = teamOf(player.getUniqueId());
            if (ownTeam == null) { msg(player, "§cYou are not in a team."); return true; }
            if (ownTeam.owner.equals(player.getUniqueId())) { msg(player, "§cThe owner cannot leave. Transfer ownership or disband the team."); return true; }
            ownTeam.members.remove(player.getUniqueId());
            playerTeams.remove(player.getUniqueId());
            player.setDisplayName(player.getName());
            player.setPlayerListName(player.getName());
            refreshTeam(ownTeam);
            saveTeams();
            msg(player, "§aYou left the team.");
            return true;
        }
        if (!command.getName().equalsIgnoreCase("team")) return false;
        if (args.length == 0) {
            msg(sender, "§e/team create <name> <color> | invite <player> | accept | leave");
            msg(sender, "§e/team chat | kick <player> | ban <player> | unban <player>");
            msg(sender, "§e/team mute <player> | unmute <player> | hide <player> | show <player>");
            msg(sender, "§e/team color <color> | /leave team");
            if (sender.isOp()) msg(sender, "§c/team private <on|off> | disable <player> | enable <player>");
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);

        if (sub.equals("private") || sub.equals("privet")) {
            if (!sender.isOp()) { msg(sender, "§cOnly operators can use this."); return true; }
            if (args.length < 2 || !(args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("off"))) {
                msg(sender, "§eUsage: /team private <on|off>"); return true;
            }
            teamCreationPrivate = args[1].equalsIgnoreCase("on"); saveTeams();
            msg(sender, teamCreationPrivate ? "§cTeam creation is now locked." : "§aTeam creation is now open.");
            return true;
        }
        if (sub.equals("disable") || sub.equals("despale") || sub.equals("enable")) {
            if (!sender.isOp() || args.length < 2) { msg(sender, "§cOperator only. Usage: /team " + sub + " <player>"); return true; }
            OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
            if (sub.equals("disable") || sub.equals("despale")) createBlocked.add(target.getUniqueId());
            else createBlocked.remove(target.getUniqueId());
            saveTeams(); msg(sender, "§aTeam creation permission updated for " + args[1] + "."); return true;
        }
        if (!(sender instanceof Player p)) { msg(sender, "§cThis command requires a player."); return true; }
        UUID id = p.getUniqueId();
        SoulTeam current = teamOf(id);

        if (sub.equals("create")) {
            if (teamCreationPrivate) { msg(p, "§cTeam creation is currently locked by an operator."); return true; }
            if (createBlocked.contains(id)) { msg(p, "§cYou are not allowed to create teams."); return true; }
            if (current != null) { msg(p, "§cYou are already in a team."); return true; }
            if (args.length < 3) { msg(p, "§eUsage: /team create <name> <color>"); return true; }
            String name = args[1].replaceAll("[^A-Za-z0-9_ ]", "").trim().replaceAll("\\s+", " ");
            if (name.isBlank() || name.length() > 16) { msg(p, "§cTeam name must be 1-16 characters."); return true; }
            String color = args[2].toUpperCase(Locale.ROOT);
            if (!Arrays.asList(COLORS).contains(color.toLowerCase(Locale.ROOT))) { msg(p, "§cInvalid color. Options: " + String.join(", ", COLORS)); return true; }
            if (teams.containsKey(key(name))) { msg(p, "§cThat team name is already taken."); return true; }
            SoulTeam t = new SoulTeam(name, color, id);
            teams.put(key(name), t); playerTeams.put(id, key(name)); saveTeams(); refreshTeam(t);
            msg(p, "§aTeam " + colored(color) + "[" + name + "] §acreated!"); return true;
        }
        if (sub.equals("accept")) {
            String teamKey = pendingInvites.remove(id);
            SoulTeam t = teamKey == null ? null : teams.get(teamKey);
            if (t == null) { msg(p, "§cYou have no pending team invite."); return true; }
            if (current != null) { msg(p, "§cLeave your current team first."); return true; }
            if (t.banned.contains(id)) { msg(p, "§cYou are banned from this team."); return true; }
            t.members.add(id); playerTeams.put(id, teamKey); saveTeams(); refreshTeam(t);
            msg(p, "§aYou joined " + t.name + "."); return true;
        }
        if (sub.equals("leave") || (sub.equals("leave") && args.length > 1 && args[1].equalsIgnoreCase("team"))) {
            if (current == null) { msg(p, "§cYou are not in a team."); return true; }
            if (current.owner.equals(id)) { msg(p, "§cThe owner cannot leave. Transfer ownership or disband the team."); return true; }
            current.members.remove(id); playerTeams.remove(id); saveTeams(); refreshTeam(current);
            p.setDisplayName(p.getName()); p.setPlayerListName(p.getName());
            msg(p, "§aYou left the team."); return true;
        }
        if (sub.equals("invite")) {
            if (current == null || !isOwner(p, current)) { msg(p, "§cOnly the team owner can invite players."); return true; }
            if (args.length < 2) { msg(p, "§e/team invite <player>"); return true; }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) { msg(p, "§cPlayer must be online."); return true; }
            if (teamOf(target.getUniqueId()) != null) { msg(p, "§cThat player is already in a team."); return true; }
            if (current.banned.contains(target.getUniqueId())) { msg(p, "§cThat player is banned from this team."); return true; }
            pendingInvites.put(target.getUniqueId(), key(current.name));
            msg(p, "§aInvite sent to " + target.getName() + ".");
            msg(target, "§eYou were invited to " + current.name + ". Type /team accept.");
            return true;
        }
        if (sub.equals("chat")) {
            if (current == null) { msg(p, "§cYou are not in a team."); return true; }
            if (chatMuted.contains(id)) { msg(p, "§cYou are muted from team chat."); return true; }
            if (p.hasMetadata("soul_team_chat")) p.removeMetadata("soul_team_chat", this);
            else p.setMetadata("soul_team_chat", new org.bukkit.metadata.FixedMetadataValue(this, true));
            msg(p, p.hasMetadata("soul_team_chat") ? "§aTeam chat enabled." : "§eTeam chat disabled.");
            return true;
        }
        if (sub.equals("color")) {
            if (current == null || !isOwner(p, current) || args.length < 2) { msg(p, "§eOnly the owner: /team color <color>"); return true; }
            String c = args[1].toLowerCase(Locale.ROOT);
            if (!Arrays.asList(COLORS).contains(c)) { msg(p, "§cColors: " + String.join(", ", COLORS)); return true; }
            current.color = c.toUpperCase(Locale.ROOT); saveTeams(); refreshTeam(current);
            msg(p, "§aTeam color updated."); return true;
        }
        if (Arrays.asList("kick","ban","unban","mute","unmute","hide","show").contains(sub)) {
            if (current == null || !isOwner(p, current)) { msg(p, "§cOnly the team owner can use this."); return true; }
            if (args.length < 2) { msg(p, "§eUsage: /team " + sub + " <player>"); return true; }
            OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
            UUID tid = target.getUniqueId();
            if (tid.equals(id)) { msg(p, "§cYou cannot target yourself."); return true; }
            switch (sub) {
                case "kick" -> {
                    if (!current.members.remove(tid)) { msg(p, "§cThat player is not in your team."); return true; }
                    playerTeams.remove(tid);
                    Player online = Bukkit.getPlayer(tid);
                    if (online != null) { online.setDisplayName(online.getName()); online.setPlayerListName(online.getName()); msg(online, "§cYou were kicked from " + current.name + "."); }
                    refreshTeam(current); saveTeams(); msg(p, "§aPlayer kicked.");
                }
                case "ban" -> {
                    current.members.remove(tid); playerTeams.remove(tid); current.banned.add(tid);
                    Player online = Bukkit.getPlayer(tid);
                    if (online != null) { online.setDisplayName(online.getName()); online.setPlayerListName(online.getName()); msg(online, "§cYou were banned from " + current.name + "."); }
                    refreshTeam(current); saveTeams(); msg(p, "§aPlayer banned from your team.");
                }
                case "unban" -> { current.banned.remove(tid); saveTeams(); msg(p, "§aTeam ban removed."); }
                case "mute" -> { chatMuted.add(tid); saveTeams(); msg(p, "§aPlayer muted from team chat."); }
                case "unmute" -> { chatMuted.remove(tid); saveTeams(); msg(p, "§aPlayer unmuted from team chat."); }
                case "hide" -> {
                    hiddenTargets.add(tid); saveTeams();
                    Player targetPlayer = Bukkit.getPlayer(tid);
                    if (targetPlayer != null) for (UUID member : current.members) {
                        Player viewer = Bukkit.getPlayer(member);
                        if (viewer != null) viewer.hidePlayer(this, targetPlayer);
                    }
                    msg(p, "§aPlayer hidden from your team members.");
                }
                case "show" -> {
                    hiddenTargets.remove(tid); saveTeams();
                    Player targetPlayer = Bukkit.getPlayer(tid);
                    if (targetPlayer != null) for (Player viewer : Bukkit.getOnlinePlayers()) viewer.showPlayer(this, targetPlayer);
                    msg(p, "§aPlayer visibility restored.");
                }
            }
            return true;
        }
        msg(p, "§cUnknown team command. Use /team for help.");
        return true;
    }
}
