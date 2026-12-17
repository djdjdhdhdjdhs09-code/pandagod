package rw.pandagod;

import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryType.SlotType;
import org.bukkit.event.player.PlayerDropItemEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.UUID;

public final class ItemGuardListener implements Listener {

    private final PandaGod pl;
    private final Map<UUID, Long> notified = new HashMap<>();

    public ItemGuardListener(PandaGod pl) {
        this.pl = pl;
    }

    private boolean active(Player p) {
        return pl.items && pl.worldOk(p.getWorld());
    }

    private boolean dropBlockActive(Player p) {
        if (!active(p) || !pl.getConfig().getBoolean("items.block-drop", true)) {
            return false;
        }
        if (p.hasPermission("pandagod.bypass.drop")) {
            return false;
        }
        if (p.getGameMode() == GameMode.CREATIVE && !pl.getConfig().getBoolean("items.block-creative-drop", true)) {
            return false;
        }
        return true;
    }

    private void tell(Player p) {
        long now = System.currentTimeMillis();
        Long last = notified.get(p.getUniqueId());
        if (last != null && now - last < 1500L) {
            return;
        }
        notified.put(p.getUniqueId(), now);
        p.sendActionBar(pl.comp("drop-blocked"));
    }

    private boolean allowed(Material m) {
        List<String> list = pl.getConfig().getStringList("items.allow-drop-materials");
        for (String s : list) {
            if (s.equalsIgnoreCase(m.name())) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- anti-drop

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        Player p = e.getPlayer();
        if (!dropBlockActive(p)) {
            return;
        }
        if (allowed(e.getItemDrop().getItemStack().getType())) {
            return;
        }
        e.setCancelled(true);
        pl.dropBlocked.incrementAndGet();
        tell(p);
        if (pl.debug) {
            pl.getLogger().info(p.getName() + " tried to drop " + e.getItemDrop().getItemStack().getType());
        }
    }

    /** Drop key / click outside the window while an inventory is open. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) {
            return;
        }
        if (!dropBlockActive(p)) {
            return;
        }
        ClickType ct = e.getClick();
        boolean outside = e.getSlotType() == SlotType.OUTSIDE;
        boolean dropKey = ct == ClickType.DROP || ct == ClickType.CONTROL_DROP;
        if (!outside && !dropKey) {
            return;
        }
        if (dropKey && e.getCurrentItem() != null && allowed(e.getCurrentItem().getType())) {
            return;
        }
        if (outside && e.getCursor() != null && !e.getCursor().getType().isAir() && allowed(e.getCursor().getType())) {
            return;
        }
        if (outside && (e.getCursor() == null || e.getCursor().getType().isAir())) {
            return; // nothing in hand, nothing to lose
        }
        e.setCancelled(true);
        pl.dropBlocked.incrementAndGet();
        tell(p);
    }

    /** Creative menu: throwing items out of the window. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCreative(InventoryCreativeEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) {
            return;
        }
        if (!dropBlockActive(p)) {
            return;
        }
        if (e.getSlotType() != SlotType.OUTSIDE) {
            return;
        }
        if (e.getCursor() != null && allowed(e.getCursor().getType())) {
            return;
        }
        e.setCancelled(true);
        pl.dropBlocked.incrementAndGet();
        tell(p);
    }

    // ---------------------------------------------------------------- anti-lose

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        if (!active(p)) {
            return;
        }
        if (pl.getConfig().getBoolean("items.keep-inventory-on-death", true)) {
            e.setKeepInventory(true);
            if (pl.getConfig().getBoolean("items.clear-death-drops", true)) {
                e.getDrops().clear();
            }
            pl.deathKept.incrementAndGet();
        }
        if (pl.getConfig().getBoolean("items.keep-level-on-death", true)) {
            e.setKeepLevel(true);
            e.setDroppedExp(0);
        }
    }

    // ---------------------------------------------------------------- anti-dupe (dispenser / explosion)

    private static final List<String> DEFAULT_DISPENSER_BLOCKED = List.of(
            "TNT", "TNT_MINECART", "END_CRYSTAL", "FIRE_CHARGE", "RESPAWN_ANCHOR");

    private static final Set<Material> CONTAINERS = Set.of(
            Material.CHEST, Material.TRAPPED_CHEST, Material.BARREL, Material.DISPENSER,
            Material.DROPPER, Material.HOPPER, Material.FURNACE, Material.BLAST_FURNACE,
            Material.SMOKER, Material.BREWING_STAND, Material.ENDER_CHEST);

    private boolean isContainer(Material m) {
        return CONTAINERS.contains(m) || Tag.SHULKER_BOXES.isTagged(m);
    }

    /** Dispensers / droppers: block dangerous items (TNT, crystals...) or everything. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent e) {
        if (!pl.items || !pl.worldOk(e.getBlock().getWorld())) {
            return;
        }
        if (pl.getConfig().getBoolean("items.dispenser.block-all", false)) {
            e.setCancelled(true);
            return;
        }
        List<String> list = pl.getConfig().contains("items.dispenser.blocked-materials")
                ? pl.getConfig().getStringList("items.dispenser.blocked-materials")
                : DEFAULT_DISPENSER_BLOCKED;
        Material m = e.getItem().getType();
        for (String s : list) {
            if (s.equalsIgnoreCase(m.name())) {
                e.setCancelled(true);
                if (pl.debug) {
                    pl.getLogger().info("Blocked dispenser using " + m + " at " + e.getBlock().getLocation());
                }
                return;
            }
        }
    }

    /** Containers (dispenser, chest, hopper, shulker...) can never be destroyed by explosions. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        if (!pl.items || !pl.worldOk(e.getLocation().getWorld())) {
            return;
        }
        if (!pl.getConfig().getBoolean("items.protect-containers-from-explosions", true)) {
            return;
        }
        e.blockList().removeIf(b -> isContainer(b.getType()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (!pl.items || !pl.worldOk(e.getBlock().getWorld())) {
            return;
        }
        if (!pl.getConfig().getBoolean("items.protect-containers-from-explosions", true)) {
            return;
        }
        e.blockList().removeIf(b -> isContainer(b.getType()));
    }
}
