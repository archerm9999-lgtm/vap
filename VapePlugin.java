package dev.vapes;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Color;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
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
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class VapePlugin extends JavaPlugin implements Listener, TabExecutor {

    private static final long COOLDOWN_MS = 1500;
    private static final int NAUSEA_TICKS = 160; // 8 seconds
    private static final int CANCER_HITS = 1000; // hits before lung cancer

    private NamespacedKey flavourKey;
    private NamespacedKey hitsKey;
    private NamespacedKey cancerKey;
    private NamespacedKey healthModKey;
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
        BLACK_ICE("Black Ice", Material.BLACK_CANDLE, 0x202020),
        NUT("Nut", Material.CANDLE, 0xFFFFFF);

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
        hitsKey = new NamespacedKey(this, "vape_hits");
        cancerKey = new NamespacedKey(this, "lung_cancer");
        healthModKey = new NamespacedKey(this, "lung_cancer_health");

        // Every 10s: re-apply the illness if it got cleared (milk, etc.) and cough now and then
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (Player p : getServer().getOnlinePlayers()) {
                if (!hasCancer(p)) continue;
                if (!p.hasPotionEffect(PotionEffectType.WEAKNESS) || !p.hasPotionEffect(PotionEffectType.SLOWNESS)) {
                    applyCancer(p);
                }
                if (Math.random() < 0.35) cough(p);
            }
        }, 200L, 200L);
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
        if (args.length >= 1 && args[0].equalsIgnoreCase("cure")) {
            return handleCure(sender, args);
        }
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
            player.sendMessage(Component.text("Use /vape <flavour>, /vape random or /vape hits", NamedTextColor.GRAY));
            return true;
        }
        if (args[0].equalsIgnoreCase("hits")) {
            player.sendMessage(Component.text("You've taken " + getHits(player) + " hits.", NamedTextColor.GRAY));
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
        opts.add("hits");
        if (sender.hasPermission("vape.admin")) opts.add("cure");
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

        // Nausea: 8 seconds of the wobbly screen
        p.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, NAUSEA_TICKS, 0, false, false, true));

        countHit(p);

        // Exhale after ~1 second
        getServer().getScheduler().runTaskLater(this, () -> {
            if (!p.isOnline()) return;
            Location mouth = p.getEyeLocation().add(p.getEyeLocation().getDirection().multiply(0.4)).subtract(0, 0.15, 0);
            Vector dir = p.getEyeLocation().getDirection().normalize();

            p.getWorld().playSound(mouth, Sound.ENTITY_BREEZE_IDLE_AIR, SoundCategory.PLAYERS, 0.8f, 1.5f);

            if (f == Flavour.NUT) {
                nutBlast(p, mouth, dir);
                return;
            }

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

    // ---------- Lung cancer (game joke): 1000 hits ----------

    private int getHits(Player p) {
        Integer v = p.getPersistentDataContainer().get(hitsKey, PersistentDataType.INTEGER);
        return v == null ? 0 : v;
    }

    private boolean hasCancer(Player p) {
        return p.getPersistentDataContainer().has(cancerKey, PersistentDataType.BYTE);
    }

    private void countHit(Player p) {
        if (hasCancer(p)) return;
        int hits = getHits(p) + 1;
        p.getPersistentDataContainer().set(hitsKey, PersistentDataType.INTEGER, hits);
        if (hits == CANCER_HITS - 100) {
            p.sendMessage(Component.text("Your chest feels tight...", NamedTextColor.DARK_GRAY));
        }
        if (hits >= CANCER_HITS) giveLungCancer(p);
    }

    private void giveLungCancer(Player p) {
        p.getPersistentDataContainer().set(cancerKey, PersistentDataType.BYTE, (byte) 1);
        p.showTitle(Title.title(
                Component.text("Lung cancer", NamedTextColor.DARK_RED),
                Component.text("That was hit number " + CANCER_HITS, NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(4), Duration.ofSeconds(1))));
        p.playSound(p.getLocation(), Sound.ENTITY_WITHER_AMBIENT, SoundCategory.PLAYERS, 1.0f, 0.6f);
        getServer().broadcast(Component.text(p.getName() + " got lung cancer from vaping.", NamedTextColor.DARK_RED));
        applyCancer(p);
    }

    // Permanent weakness + slowness and 4 fewer hearts until cured
    private void applyCancer(Player p) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, PotionEffect.INFINITE_DURATION, 0, false, false, true));
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, PotionEffect.INFINITE_DURATION, 0, false, false, true));
        AttributeInstance health = p.getAttribute(Attribute.MAX_HEALTH);
        if (health != null && health.getModifiers().stream().noneMatch(m -> healthModKey.equals(m.getKey()))) {
            health.addModifier(new AttributeModifier(healthModKey, -8.0,
                    AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY));
        }
    }

    private void cough(Player p) {
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_HURT, SoundCategory.PLAYERS, 0.8f, 0.7f);
        p.sendActionBar(Component.text("*coughs*", NamedTextColor.GRAY));
    }

    private void cure(Player p) {
        p.getPersistentDataContainer().remove(cancerKey);
        p.getPersistentDataContainer().remove(hitsKey);
        p.removePotionEffect(PotionEffectType.WEAKNESS);
        p.removePotionEffect(PotionEffectType.SLOWNESS);
        AttributeInstance health = p.getAttribute(Attribute.MAX_HEALTH);
        if (health != null) {
            for (AttributeModifier m : new ArrayList<>(health.getModifiers())) {
                if (healthModKey.equals(m.getKey())) health.removeModifier(m);
            }
        }
    }

    private boolean handleCure(CommandSender sender, String[] args) {
        if (!sender.hasPermission("vape.admin")) {
            sender.sendMessage(Component.text("You don't have permission.", NamedTextColor.RED));
            return true;
        }
        Player target = args.length >= 2 ? getServer().getPlayerExact(args[1])
                : (sender instanceof Player self ? self : null);
        if (target == null) {
            sender.sendMessage(Component.text("Usage: /vape cure <player>", NamedTextColor.RED));
            return true;
        }
        cure(target);
        sender.sendMessage(Component.text("Cured " + target.getName() + " and reset their hits.", NamedTextColor.GREEN));
        return true;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (hasCancer(e.getPlayer())) applyCancer(e.getPlayer());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (hasCancer(p)) getServer().getScheduler().runTaskLater(this, () -> applyCancer(p), 1L);
    }

    // Nut flavour: a big spray of white particles shot forward
    private void nutBlast(Player p, Location mouth, Vector dir) {
        p.getWorld().playSound(mouth, Sound.ENTITY_SLIME_SQUISH, SoundCategory.PLAYERS, 1.0f, 1.2f);
        Particle.DustOptions white = new Particle.DustOptions(Color.WHITE, 1.5f);

        // Several pulses over a few ticks so it keeps spraying
        for (int i = 0; i < 6; i++) {
            final int delay = i * 2;
            getServer().getScheduler().runTaskLater(this, () -> {
                if (!p.isOnline()) return;
                Location from = p.getEyeLocation()
                        .add(p.getEyeLocation().getDirection().multiply(0.4)).subtract(0, 0.15, 0);
                Vector d = p.getEyeLocation().getDirection().normalize();
                // Fast white streaks shooting forward
                p.getWorld().spawnParticle(Particle.END_ROD, from, 0, d.getX(), d.getY(), d.getZ(), 0.6);
                p.getWorld().spawnParticle(Particle.CLOUD, from, 0, d.getX(), d.getY(), d.getZ(), 0.4);
                // Scattered white dust
                p.getWorld().spawnParticle(Particle.DUST, from.clone().add(d.clone().multiply(1.2)),
                        25, 0.3, 0.2, 0.3, 0, white);
            }, delay);
        }
    }
}
