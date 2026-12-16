package rw.pandagod;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class GodCommand implements TabExecutor {

    private static final List<String> SUB = List.of("reload", "status", "toggle", "alerts");
    private static final List<String> FLAGS = List.of("combat", "damage", "items", "alerts", "console", "debug");

    private final PandaGod pl;

    public GodCommand(PandaGod pl) {
        this.pl = pl;
    }

    private String state(boolean b) {
        return b ? "<green>ON" : "<red>OFF";
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (!s.hasPermission("pandagod.admin")) {
            s.sendMessage(pl.comp("no-permission"));
            return true;
        }
        if (a.length == 0) {
            s.sendMessage(pl.comp("unknown"));
            return true;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "reload":
                pl.reloadAll();
                s.sendMessage(pl.comp("reloaded"));
                return true;

            case "status":
                s.sendMessage(pl.comp("status-header"));
                line(s, "combat (reach+hitbox)", state(pl.combat) + " <gray>- blocked reach <white>" + pl.reachBlocked.get() + "<gray>, hitbox <white>" + pl.hitboxBlocked.get());
                line(s, "damage clamp", state(pl.damage) + " <gray>- clamped <white>" + pl.damageClamped.get());
                line(s, "items", state(pl.items) + " <gray>- drops blocked <white>" + pl.dropBlocked.get() + "<gray>, deaths kept <white>" + pl.deathKept.get());
                line(s, "alerts", state(pl.alerts) + " <gray>console " + state(pl.console) + " <gray>debug " + state(pl.debug));
                return true;

            case "toggle":
                if (a.length < 2) {
                    s.sendMessage(pl.comp("toggle-usage"));
                    return true;
                }
                Boolean now = pl.toggle(a[1]);
                if (now == null) {
                    s.sendMessage(pl.comp("toggle-usage"));
                    return true;
                }
                s.sendMessage(pl.comp("toggled",
                        Placeholder.unparsed("name", a[1].toLowerCase(Locale.ROOT)),
                        Placeholder.parsed("state", state(now))));
                return true;

            case "alerts":
                if (!(s instanceof Player p)) {
                    s.sendMessage(Component.text("Players only."));
                    return true;
                }
                boolean on = pl.flipAlerts(p.getUniqueId());
                s.sendMessage(pl.comp(on ? "alerts-on" : "alerts-off"));
                return true;

            default:
                s.sendMessage(pl.comp("unknown"));
                return true;
        }
    }

    private void line(CommandSender s, String name, String value) {
        s.sendMessage(pl.comp("status-line",
                Placeholder.unparsed("name", name),
                Placeholder.parsed("value", value)));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (!s.hasPermission("pandagod.admin")) {
            return out;
        }
        if (a.length == 1) {
            for (String x : SUB) {
                if (x.startsWith(a[0].toLowerCase(Locale.ROOT))) {
                    out.add(x);
                }
            }
        } else if (a.length == 2 && a[0].equalsIgnoreCase("toggle")) {
            for (String x : FLAGS) {
                if (x.startsWith(a[1].toLowerCase(Locale.ROOT))) {
                    out.add(x);
                }
            }
        }
        return out;
    }
}
