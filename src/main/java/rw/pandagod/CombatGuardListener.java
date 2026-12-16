package rw.pandagod;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class CombatGuardListener implements Listener {

    private final PandaGod pl;
    /** horizontal blocks moved per move event (about per tick) for each player */
    private final Map<UUID, Double> speed = new HashMap<>();

    public CombatGuardListener(PandaGod pl) {
        this.pl = pl;
    }

    // ---------------------------------------------------------------- speed tracking

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom();
        Location to = e.getTo();
        if (to == null) {
            return;
        }
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        speed.put(e.getPlayer().getUniqueId(), Math.sqrt(dx * dx + dz * dz));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        speed.remove(e.getPlayer().getUniqueId());
        pl.forget(e.getPlayer().getUniqueId());
    }

    private double speedOf(Entity en) {
        if (en instanceof Player p) {
            Double s = speed.get(p.getUniqueId());
            return s == null ? 0.0 : s;
        }
        Vector v = en.getVelocity();
        return Math.sqrt(v.getX() * v.getX() + v.getZ() * v.getZ());
    }

    // ---------------------------------------------------------------- reach + hitbox

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!pl.combat) {
            return;
        }
        if (e.getCause() != DamageCause.ENTITY_ATTACK) {
            return;
        }
        if (!(e.getDamager() instanceof Player attacker)) {
            return;
        }
        if (!(e.getEntity() instanceof LivingEntity victim)) {
            return;
        }
        if (victim == attacker || victim.getWorld() != attacker.getWorld()) {
            return;
        }
        if (!pl.worldOk(attacker.getWorld())) {
            return;
        }
        GameMode gm = attacker.getGameMode();
        if (gm == GameMode.SPECTATOR || attacker.hasPermission("pandagod.bypass")) {
            return;
        }
        if (attacker.getVehicle() != null && attacker.getVehicle() == victim) {
            return;
        }

        // lag compensation (blocks)
        double comp = 0.0;
        if (pl.lagComp && pl.pingFactor > 0.0) {
            int ping = Math.max(0, Math.min(attacker.getPing(), pl.maxPing));
            double ticks = ping / 50.0;
            comp = (speedOf(attacker) + speedOf(victim)) * ticks * pl.pingFactor;
            if (comp > pl.maxCompensation) {
                comp = pl.maxCompensation;
            }
        }

        Location eyeLoc = attacker.getEyeLocation();
        Vector eye = eyeLoc.toVector();
        BoundingBox box = victim.getBoundingBox();

        // 1) reach: distance from the eye to the closest point of the victim's hitbox
        double cx = clamp(eye.getX(), box.getMinX(), box.getMaxX());
        double cy = clamp(eye.getY(), box.getMinY(), box.getMaxY());
        double cz = clamp(eye.getZ(), box.getMinZ(), box.getMaxZ());
        double dist = eye.distance(new Vector(cx, cy, cz));

        double vanilla = gm == GameMode.CREATIVE ? pl.reachCreative : pl.reachSurvival;
        double maxReach = vanilla + pl.reachTolerance + comp;

        if (dist > maxReach) {
            e.setCancelled(true);
            pl.reachBlocked.incrementAndGet();
            pl.alert(attacker, "Reach", fmt(dist) + " > " + fmt(maxReach) + " vs " + victim.getName());
            return;
        }

        // 2) hitbox / angle: the look direction must hit the (slightly expanded) hitbox
        BoundingBox big = box.clone().expand(pl.hitboxExpand + comp);
        RayTraceResult hit = big.rayTrace(eye, eyeLoc.getDirection(), maxReach + 1.0);
        if (hit == null) {
            // standing inside the (expanded) box also counts as a legit hit
            if (!big.contains(eye)) {
                e.setCancelled(true);
                pl.hitboxBlocked.incrementAndGet();
                pl.alert(attacker, "Hitbox", "not aiming at " + victim.getName() + " dist " + fmt(dist));
            }
        }
    }

    // ---------------------------------------------------------------- damage clamp

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!pl.damage) {
            return;
        }
        Entity victim = e.getEntity();
        if (!pl.worldOk(victim.getWorld())) {
            return;
        }
        String mode = pl.getConfig().getString("damage.victims", "PLAYERS");
        if (!"ALL".equalsIgnoreCase(mode) && !(victim instanceof Player)) {
            return;
        }

        DamageCause cause = e.getCause();
        switch (cause) {
            case VOID:
            case KILL:
            case SUICIDE:
            case WORLD_BORDER:
            case CUSTOM:
                return;
            default:
                break;
        }

        // who is responsible (a player directly or by projectile)?
        Player owner = null;
        if (e instanceof EntityDamageByEntityEvent be) {
            Entity d = be.getDamager();
            if (d instanceof Player p) {
                owner = p;
            } else if (d instanceof Projectile pr && pr.getShooter() instanceof Player p2) {
                owner = p2;
            }
        }
        if (owner != null && owner.hasPermission("pandagod.bypass")) {
            return;
        }

        double finalDmg = e.getFinalDamage();
        if (Double.isNaN(finalDmg) || Double.isInfinite(e.getDamage())) {
            e.setCancelled(true);
            pl.damageClamped.incrementAndGet();
            if (owner != null) {
                pl.alert(owner, "Damage", "invalid value cancelled");
            }
            return;
        }

        double cap = capFor(cause, owner != null);
        if (cap <= 0.0 || finalDmg <= cap) {
            return;
        }

        double before = finalDmg;
        for (int i = 0; i < 3; i++) {
            double cur = e.getFinalDamage();
            if (cur <= cap * 1.02) {
                break;
            }
            if (e.getDamage() <= 0.0) {
                break;
            }
            e.setDamage(e.getDamage() * (cap / cur));
        }
        pl.damageClamped.incrementAndGet();
        if (owner != null) {
            pl.alert(owner, "Damage", fmt(before) + " -> " + fmt(e.getFinalDamage()) + " (" + cause.name() + ")");
        } else if (pl.debug) {
            pl.getLogger().info("Damage clamped " + fmt(before) + " -> " + fmt(e.getFinalDamage()) + " (" + cause.name() + ") on " + victim.getName());
        }
    }

    private double capFor(DamageCause cause, boolean byPlayer) {
        if (byPlayer && pl.getConfig().contains("damage.caps.PLAYER_ATTACK")) {
            if (cause == DamageCause.ENTITY_ATTACK || cause == DamageCause.ENTITY_SWEEP_ATTACK || cause == DamageCause.PROJECTILE) {
                return pl.getConfig().getDouble("damage.caps.PLAYER_ATTACK");
            }
        }
        String key = "damage.caps." + cause.name().toUpperCase(Locale.ROOT);
        if (pl.getConfig().contains(key)) {
            return pl.getConfig().getDouble(key);
        }
        return pl.getConfig().getDouble("damage.default-cap", 100.0);
    }

    // ---------------------------------------------------------------- helpers

    private static double clamp(double v, double min, double max) {
        return v < min ? min : (v > max ? max : v);
    }

    private static String fmt(double d) {
        return String.format(Locale.ROOT, "%.2f", d);
    }
              }
