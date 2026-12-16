package rw.pandagod;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

public final class PandaGod extends JavaPlugin {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    // cached settings
    public boolean combat, damage, items, alerts, console, debug;
    public double reachSurvival, reachCreative, reachTolerance, hitboxExpand;
    public boolean lagComp;
    public double pingFactor, maxCompensation;
    public int maxPing;
    public long alertCooldownMs;
    private Set<String> worlds = new HashSet<>();

    // counters shown in /pandagod status
    public final AtomicLong reachBlocked = new AtomicLong();
    public final AtomicLong hitboxBlocked = new AtomicLong();
    public final AtomicLong damageClamped = new AtomicLong();
    public final AtomicLong dropBlocked = new AtomicLong();
    public final AtomicLong deathKept = new AtomicLong();

    private final Set<UUID> mutedStaff = new HashSet<>();
    private final Map<UUID, Long> lastAlert = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();

        getServer().getPluginManager().registerEvents(new CombatGuardListener(this), this);
        getServer().getPluginManager().registerEvents(new ItemGuardListener(this), this);

        PluginCommand cmd = getCommand("pandagod");
        if (cmd != null) {
            GodCommand gc = new GodCommand(this);
            cmd.setExecutor(gc);
            cmd.setTabCompleter(gc);
        }
        getLogger().info("PANDA.god enabled.");
    }

    @Override
    public void onDisable() {
        lastAlert.clear();
    }

    public void reloadAll() {
        reloadConfig();
        loadSettings();
    }

    public void loadSettings() {
        combat = getConfig().getBoolean("modules.combat", true);
        damage = getConfig().getBoolean("modules.damage", true);
        items = getConfig().getBoolean("modules.items", true);
        alerts = getConfig().getBoolean("alerts.enabled", true);
        console = getConfig().getBoolean("alerts.console", true);
        debug = getConfig().getBoolean("alerts.debug", false);
        alertCooldownMs = Math.max(0L, (long) (getConfig().getDouble("alerts.cooldown-seconds", 3.0) * 1000.0));

        reachSurvival = getConfig().getDouble("combat.reach.survival", 3.0);
        reachCreative = getConfig().getDouble("combat.reach.creative", 5.0);
        reachTolerance = getConfig().getDouble("combat.reach.tolerance", 0.45);
        hitboxExpand = getConfig().getDouble("combat.hitbox.expand", 0.30);
        lagComp = getConfig().getBoolean("combat.lag-compensation.enabled", true);
        pingFactor = getConfig().getDouble("combat.lag-compensation.ping-factor", 1.0);
        maxPing = getConfig().getInt("combat.lag-compensation.max-ping", 400);
        maxCompensation = getConfig().getDouble("combat.lag-compensation.max-compensation", 2.0);

        worlds = new HashSet<>();
        List<String> list = getConfig().getStringList("worlds");
        for (String s : list) {
            worlds.add(s.toLowerCase());
        }
    }

    public boolean worldOk(World w) {
        return worlds.isEmpty() || (w != null && worlds.contains(w.getName().toLowerCase()));
    }

    /** Toggle a module/flag, save to config, return the new state. Returns null if the name is unknown. */
    public Boolean toggle(String name) {
        String path;
        switch (name.toLowerCase()) {
            case "combat": path = "modules.combat"; break;
            case "damage": path = "modules.damage"; break;
            case "items": path = "modules.items"; break;
            case "alerts": path = "alerts.enabled"; break;
            case "console": path = "alerts.console"; break;
            case "debug": path = "alerts.debug"; break;
            default: return null;
        }
        boolean now = !getConfig().getBoolean(path, false);
        getConfig().set(path, now);
        saveConfig();
        loadSettings();
        return now;
    }

    public boolean isMuted(UUID id) {
        return mutedStaff.contains(id);
    }

    /** Flip a staff member's alert opt-out. Returns true if they now receive alerts. */
    public boolean flipAlerts(UUID id) {
        if (mutedStaff.remove(id)) {
            return true;
        }
        mutedStaff.add(id);
        return false;
    }

    public String msg(String key) {
        return getConfig().getString("messages." + key, "");
    }

    public Component comp(String key, TagResolver... extra) {
        TagResolver prefix = Placeholder.parsed("prefix", msg("prefix"));
        TagResolver all = TagResolver.resolver(prefix, TagResolver.resolver(extra));
        return MM.deserialize(msg(key), all);
    }

    /** Staff / console alert. Rate limited per offender unless debug is on. */
    public void alert(Player offender, String type, String detail) {
        if (!alerts && !debug) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!debug) {
            Long last = lastAlert.get(offender.getUniqueId());
            if (last != null && now - last < alertCooldownMs) {
                return;
            }
        }
        lastAlert.put(offender.getUniqueId(), now);

        Component c = comp("alert",
                Placeholder.unparsed("player", offender.getName()),
                Placeholder.unparsed("type", type),
                Placeholder.unparsed("detail", detail));

        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission("pandagod.alert") && !mutedStaff.contains(p.getUniqueId())) {
                p.sendMessage(c);
            }
        }
        if (console || debug) {
            getLogger().info(offender.getName() + " - " + type + " (" + detail + ")");
        }
    }

    public void forget(UUID id) {
        lastAlert.remove(id);
        mutedStaff.remove(id);
    }
                                        }
