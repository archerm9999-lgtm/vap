package dev.vapes;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class VapePlugin extends JavaPlugin implements Listener, TabExecutor {

    private static final long COOLDOWN_MS = 1500;

    private NamespacedKey flavourKey;
    private final Map<UUID, Long> cooldowns = new HashMap<>();

    public enum Flavour {
        BLUEBERRY_ICE("Blueberry Ice", Material.BLUE_CANDLE, 0x3050FF),
        WATERMELON("Watermelon", Material.RED_CANDLE, 0xFF4060),
        MANGO("Mango", Material.ORANGE_CANDLE, 0xFFA020),
        GRAPE("Grape", Material.PURPLE_CANDLE, 0x8030C0),
        SOUR_APPLE("Sour Apple", Material.LIME_CANDLE, 0x80E020),
        KIWI("Kiwi", Material.GREEN_CANDLE, 0x308020),
        STRAWBERRY("Strawberry", Material.PINK_CANDLE, 0xFF80A0),
        BUBBLEGUM("Bubblegum", Material.MAGENTA_CANDLE, 0xD040C0),
        LEMON("Lemon", Material.YELLOW_CANDLE, 0xFFE830),
        BLUE_RAZZ("Blue Razz", Material.LIGHT_BLUE_CANDLE, 0x60C0FF),
        COTTON_CANDY("Cotton Candy", Material.CYAN_CANDLE, 0x30C0C0),
        COLA("Cola", Material.BROWN_CANDLE, 0x704020),
        MENTHOL("Menthol", Material.WHITE_CANDLE, 0xF0F0F0),
        ARCTIC_MINT("Arctic Mint", Material.LIGHT_GRAY_CANDLE, 0xB0C8C8),
        GRAY_SMOKE("Smoke", Material.GRAY_CANDLE, 0x606060),
        BLACK_ICE("Black Ice", Material.BLACK_CANDLE, 0x202020);

        final String display;
        final Material material;
        final Color color;

        Flavour(String display, Material material, int rgb) {
            this.display = display;
            this.material = material;
            this.color = Color.fromRGB(rgb);
        }

        String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        static Flavour byId(String s) {
            for (Flavour f : values()) {
                if (f.id().equalsIgnoreCase(s.replace(' ', '_').replace('-', '_'))) return f;
            }
            return null;
        }
    }

    @Override
    public void onEnable() {
        flavourKey = new NamespacedKey(this, "vape_flavour");
        getServer().getPluginManager().registerEvents(this, this);
        var cmd = getCommand("vape");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }
        getLogger().info("VapePlugin enabled.");
    }

    // ---------- Command ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Players only.");
            return true;
        }
        if (!player.hasPermission("vape.use")) {
            player.sendMessage(Component.text("You don't have permission.", NamedTextColor.RED));
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            player.sendMessage(Component.text("Flavours: ", NamedTextColor.GRAY)
                    .append(Component.text(String.join(", ", allIds()), NamedTextColor.AQUA)));
            player.sendMessage(Component.text("Use /vape <flavour>, or /vape random", NamedTextColor.GRAY));
            return true;
        }

        Flavour flavour;
        if (args[0].equalsIgnoreCase("random")) {
            Flavour[] all = Flavour.values();
            flavour = all[(int) (Math.random() * all.length)];
        } else {
            flavour = Flavour.byId(args[0]);
        }
        if (flavour == null) {
            player.sendMessage(Component.text("Unknown flavour. Try /vape list", NamedTextColor.RED));
            return true;
        }

        player.getInventory().addItem(createVape(flavour)).values()
                .forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
        player.sendMessage(Component.text("Got a " + flavour.display + " vape. Right-click to hit it.",
                NamedTextColor.GREEN));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return List.of();
        List<String> opts = allIds();
        opts.add("list");
        opts.add("random");
        String prefix = args[0].toLowerCase(Locale.ROOT);
        opts.removeIf(s -> !s.startsWith(prefix));
        return opts;
    }

    private List<String> allIds() {
        List<String> ids = new ArrayList<>();
        for (Flavour f : Flavour.values()) ids.add(f.id());
        return ids;
    }

    // ---------- Item ----------

    private ItemStack createVape(Flavour f) {
        ItemStack item = new ItemStack(f.material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(f.display + " Vape")
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Right-click to hit", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false)));
        meta.getPersistentDataContainer().set(flavourKey, PersistentDataType.STRING, f.id());
        item.setItemMeta(meta);
        return item;
    }

    private Flavour getFlavour(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        String id = item.getItemMeta().getPersistentDataContainer()
                .get(flavourKey, PersistentDataType.STRING);
        return id == null ? null : Flavour.byId(id);
    }

    // ---------- Events ----------

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        // Vapes are not placeable candles
        if (getFlavour(e.getItemInHand()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        Player p = e.getPlayer();
        Flavour f = getFlavour(p.getInventory().getItemInMainHand());
        if (f == null) return;

        e.setCancelled(true);
        if (!p.hasPermission("vape.use")) return;

        long now = System.currentTimeMillis();
        Long last = cooldowns.get(p.getUniqueId());
        if (last != null && now - last < COOLDOWN_MS) return;
        cooldowns.put(p.getUniqueId(), now);

        hit(p, f);
    }

    private void hit(Player p, Flavour f) {
        // Inhale: little crackle + sound
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_CANDLE_AMBIENT, SoundCategory.PLAYERS, 1.0f, 1.6f);
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_FIRE_AMBIENT, SoundCategory.PLAYERS, 0.6f, 1.8f);
        p.sendActionBar(Component.text("*inhales " + f.display + "*", NamedTextColor.GRAY));

        // Exhale after ~1 second
        getServer().getScheduler().runTaskLater(this, () -> {
            if (!p.isOnline()) return;
            Location mouth = p.getEyeLocation().add(p.getEyeLocation().getDirection().multiply(0.4)).subtract(0, 0.15, 0);
            Vector dir = p.getEyeLocation().getDirection().normalize();

            p.getWorld().playSound(mouth, Sound.ENTITY_BREEZE_IDLE_AIR, SoundCategory.PLAYERS, 0.8f, 1.5f);

            // Burst of cloud blowing forward
            p.getWorld().spawnParticle(Particle.CLOUD, mouth, 0, dir.getX(), dir.getY(), dir.getZ(), 0.12);
            // Extra lingering coloured cloud
            Particle.DustOptions dust = new Particle.DustOptions(f.color, 1.8f);
            p.getWorld().spawnParticle(Particle.DUST, mouth.clone().add(dir.clone().multiply(0.5)),
                    30, 0.25, 0.15, 0.25, 0, dust);
            p.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, mouth, 0,
                    dir.getX(), dir.getY() + 0.02, dir.getZ(), 0.05);
        }, 20L);
    }
}
