package de.raindancer.core.moderation.xray;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import de.raindancer.core.moderation.players.AdminModes;
import de.raindancer.core.platform.util.Scheduling;
import io.papermc.paper.event.packet.PlayerChunkLoadEvent;
import io.papermc.paper.event.packet.PlayerChunkUnloadEvent;
import io.papermc.paper.math.Position;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Runs the {@link XrayEngine} on a server: sends the bait veins along with each chunk, takes them back before anybody
 * could honestly see one, and has every dug block judged. It never changes a block, never punishes and never tells
 * anybody: the evidence lies in {@link MiningRecords} for whoever looks.
 */
public final class XrayWatch implements Listener, AutoCloseable {

    /** How often veins near a player are checked against openings that no event announced. */
    private static final int CHECK_TICKS = 40;
    private static final int CHECK_HEIGHT = 16;
    private static final int SIGHT_FOR_TICKS = 20;
    private static final int SAVE_SECONDS = 60;
    private static final int REMEMBERED_CHUNKS = 8192;
    private static final double DAY_MILLIS = 86_400_000;

    private static final class Watched {
        final Miner miner = new Miner();
        UUID world;
        int distance = 1;
        Material sightRock;
        int sightUntil;
    }

    /** One world's layers, and the shown veins of chunks asked about lately. */
    private record Layer(BaitLayers all, Map<Long, List<BaitVein>> shown) {

        List<BaitVein> shownIn(int chunkX, int chunkZ) {
            if (shown.size() > REMEMBERED_CHUNKS) {
                shown.clear();
            }
            return shown.computeIfAbsent(BlockKey.chunk(chunkX, chunkZ), ignored -> all.shownIn(chunkX, chunkZ));
        }
    }

    /** Told when evidence against somebody weighs more than before, on the thread that region runs on. */
    @FunctionalInterface
    public interface Listening {
        void scored(UUID player, String name, double before, double after);
    }

    private final Plugin plugin;
    private final byte[] secret;
    private final MiningRecords records;
    private final Predicate<Player> exempt;
    private final Rock rock = Rock.ofServer();
    private final Map<UUID, Watched> players = new ConcurrentHashMap<>();
    private final Map<UUID, Layer> layers = new ConcurrentHashMap<>();
    private final Map<Material, BlockData> fakes = new ConcurrentHashMap<>();
    private volatile XraySettings settings;
    private volatile XrayEngine engine;
    private volatile Listening listening;
    private io.papermc.paper.threadedregions.scheduler.ScheduledTask saving;

    /**
     * @param secret what the baits' places are drawn from; whoever knows it can tell them from real ore
     * @param exempt who is neither watched nor shown baits, besides creative, spectator and admin mode
     */
    public XrayWatch(Plugin plugin, byte[] secret, MiningRecords records, XraySettings settings, Predicate<Player> exempt) {
        this.plugin = plugin;
        this.secret = secret.clone();
        this.records = records;
        this.exempt = exempt;
        settings(settings);
    }

    /** Starts watching, whoever is already online included. Register it as a listener as well. */
    public void start() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            Scheduling.async(plugin, () -> records.load(player.getUniqueId(), player.getName()));
            Scheduling.entity(plugin, player, () -> {
                watch(player);
                for (long key : player.getSentChunkKeys()) {
                    lay(player, player.getWorld(), (int) key, (int) (key >> 32));
                }
            });
        }
        saving = Scheduling.asyncTimer(plugin, SAVE_SECONDS, SAVE_SECONDS, task -> records.saveAll());
    }

    public void settings(XraySettings fresh) {
        XraySettings before = settings;
        settings = fresh;
        engine = new XrayEngine(rock, fresh.ores());
        if (before != null && before.veinsPerTenChunks() != fresh.veinsPerTenChunks()) {
            layers.clear();
        }
    }

    /** One listener; for a plugin that passes suspicion on. Null for none. */
    public void listening(Listening listener) {
        this.listening = listener;
    }

    /** Blocks of fake ore somebody's client shows right now. Only on their own thread. */
    public int baitsShownTo(Player player) {
        Watched watched = players.get(player.getUniqueId());
        return watched == null ? 0 : watched.miner.showing();
    }

    @Override
    public void close() {
        if (saving != null) {
            saving.cancel();
        }
        if (!Scheduling.isFolia()) {
            Bukkit.getOnlinePlayers().forEach(this::takeAllBack);
        }
        players.clear();
        records.saveAll();
    }

    private boolean free(Player player) {
        return player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR
                || AdminModes.isOn(player.getUniqueId()) || exempt.test(player);
    }

    private Layer layer(World world) {
        return layers.computeIfAbsent(world.getUID(), id -> new Layer(new BaitLayers(secret, id, world.getEnvironment(),
                world.getMinHeight(), settings.veinsPerTenChunks()), new ConcurrentHashMap<>()));
    }

    // ------------------------------------------------------------------ coming and going

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() == AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            records.load(event.getUniqueId(), event.getName());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        watch(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        players.remove(id);
        Scheduling.async(plugin, () -> records.release(id));
    }

    private void watch(Player player) {
        Scheduling.entityTimer(plugin, player, CHECK_TICKS, CHECK_TICKS, task -> {
            if (player.isOnline()) {
                check(player);
            } else {
                task.cancel();
            }
        });
    }

    // ------------------------------------------------------------------ showing baits

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkSent(PlayerChunkLoadEvent event) {
        lay(event.getPlayer(), event.getWorld(), event.getChunk().getX(), event.getChunk().getZ());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkGone(PlayerChunkUnloadEvent event) {
        Watched watched = players.get(event.getPlayer().getUniqueId());
        if (watched != null && event.getWorld().getUID().equals(watched.world)) {
            watched.miner.chunkGone(event.getChunk().getX(), event.getChunk().getZ());
        }
    }

    private void lay(Player player, World world, int chunkX, int chunkZ) {
        if (!settings.enabled() || layer(world).all().isEmpty() || free(player)) {
            return;
        }
        Watched watched = players.computeIfAbsent(player.getUniqueId(), ignored -> new Watched());
        if (!world.getUID().equals(watched.world)) {
            watched.world = world.getUID();
            watched.miner.forgetShown();
        }
        WorldView view = new WorldView(world);
        Map<Position, BlockData> send = new HashMap<>();
        List<BaitVein> laid = new ArrayList<>(2);
        for (BaitVein vein : layer(world).shownIn(chunkX, chunkZ)) {
            if (!vein.fits(view, rock, watched.distance)) {
                continue;
            }
            for (int i = 0; i < vein.size(); i++) {
                Material host = view.at(vein.blockX(i), vein.blockY(i), vein.blockZ(i));
                send.put(Position.block(vein.blockX(i), vein.blockY(i), vein.blockZ(i)),
                        fakes.computeIfAbsent(rock.fake(vein.kind(), host), Material::createBlockData));
            }
            laid.add(vein);
        }
        watched.miner.lay(chunkX, chunkZ, laid);
        if (!send.isEmpty()) {
            player.sendMultiBlockChange(send);
        }
    }

    // ------------------------------------------------------------------ taking them back

    /** Before the client has broken anything next to a bait, the bait is rock again. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDigStart(BlockDamageEvent event) {
        Watched watched = players.get(event.getPlayer().getUniqueId());
        if (watched == null) {
            return;
        }
        Block block = event.getBlock();
        restore(event.getPlayer(), block.getWorld(), watched.miner.withdraw(block.getX(), block.getY(), block.getZ(),
                sight(event.getPlayer(), watched, block)));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Block block = event.getBlock();
        boolean judged = judge(player, block);
        opened(block, judged ? player : null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().forEach(block -> opened(block, null));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().forEach(block -> opened(block, null));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonOut(BlockPistonExtendEvent event) {
        event.getBlocks().forEach(block -> opened(block, null));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonIn(BlockPistonRetractEvent event) {
        event.getBlocks().forEach(block -> opened(block, null));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        opened(event.getBlock(), null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDestroy(BlockDestroyEvent event) {
        opened(event.getBlock(), null);
    }

    /** Falling gravel, endermen, silverfish. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityChange(EntityChangeBlockEvent event) {
        if (rock.open(event.getTo())) {
            opened(event.getBlock(), null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Watched watched = players.get(event.getPlayer().getUniqueId());
        Block block = event.getBlock();
        if (watched != null && rock.ore(block.getType()) != null) {
            watched.miner.knows(block.getX(), block.getY(), block.getZ());
        }
    }

    /** A block opened up: whoever is shown a vein too near to it gets the real rock, and it will not count. */
    private void opened(Block block, Player except) {
        World world = block.getWorld();
        Layer layer = layer(world);
        if (!settings.enabled() || !layer.all().reaches(block.getY()) || rock.open(block.getType())) {
            return;
        }
        int x = block.getX();
        int y = block.getY();
        int z = block.getZ();
        int reach = SightDistance.MAX + BaitVein.EXTENT;
        for (int cx = (x - reach) >> 4; cx <= (x + reach) >> 4; cx++) {
            for (int cz = (z - reach) >> 4; cz <= (z + reach) >> 4; cz++) {
                for (BaitVein vein : layer.shownIn(cx, cz)) {
                    if (!vein.near(x, y, z, SightDistance.MAX)) {
                        continue;
                    }
                    Collection<Player> seers = world.getPlayersSeeingChunk(cx, cz);
                    for (Player seer : seers) {
                        if (!seer.equals(except)) {
                            Scheduling.onOwner(plugin, seer, () -> drop(seer, world, vein, x, y, z));
                        }
                    }
                }
            }
        }
    }

    private void drop(Player seer, World world, BaitVein vein, int x, int y, int z) {
        Watched watched = players.get(seer.getUniqueId());
        if (watched != null && world.getUID().equals(watched.world) && vein.near(x, y, z, watched.distance)
                && watched.miner.drop(vein)) {
            restore(seer, world, List.of(vein));
        }
    }

    /** What no event tells: blocks set by commands and other plugins, a faster pickaxe, a worse ping, a game mode. */
    private void check(Player player) {
        Watched watched = players.get(player.getUniqueId());
        World world = player.getWorld();
        if (watched == null || !world.getUID().equals(watched.world)) {
            return;
        }
        if (!settings.enabled() || free(player)) {
            takeAllBack(player);
            return;
        }
        Location feet = player.getLocation();
        Block below = world.getBlockAt(feet.getBlockX(), feet.getBlockY() - 1, feet.getBlockZ());
        int distance = rock.natural(below.getType()) ? sight(player, watched, below) : watched.distance;
        WorldView view = new WorldView(world);
        List<BaitVein> exposed = new ArrayList<>(0);
        watched.miner.visibleAround(feet.getBlockX(), feet.getBlockZ(), 1, vein -> {
            if (Math.abs(vein.y() - feet.getBlockY()) <= CHECK_HEIGHT && !SightDistance.sealedAll(view, rock, vein, distance)) {
                exposed.add(vein);
            }
        });
        exposed.forEach(watched.miner::drop);
        restore(player, world, exposed);
    }

    private void takeAllBack(Player player) {
        Watched watched = players.get(player.getUniqueId());
        if (watched == null || !player.getWorld().getUID().equals(watched.world)) {
            return;
        }
        List<BaitVein> all = new ArrayList<>();
        watched.miner.visibleEverywhere(all::add);
        watched.miner.forgetShown();
        restore(player, player.getWorld(), all);
    }

    private void restore(Player player, World world, List<BaitVein> veins) {
        for (BaitVein vein : veins) {
            Runnable send = () -> {
                Map<Position, BlockData> real = new HashMap<>();
                for (int i = 0; i < vein.size(); i++) {
                    real.put(Position.block(vein.blockX(i), vein.blockY(i), vein.blockZ(i)),
                            world.getBlockData(vein.blockX(i), vein.blockY(i), vein.blockZ(i)));
                }
                player.sendMultiBlockChange(real);
            };
            if (Bukkit.isOwnedByCurrentRegion(world, vein.x() >> 4, vein.z() >> 4)) {
                send.run();
            } else {
                Scheduling.region(plugin, new Location(world, vein.x(), vein.y(), vein.z()), send);
            }
        }
    }

    // ------------------------------------------------------------------ judging

    private boolean judge(Player player, Block block) {
        XraySettings now = settings;
        if (!now.enabled() || !engine.judges(block.getType()) || free(player)) {
            return false;
        }
        MiningRecord record = records.live(player.getUniqueId());
        if (record == null) {
            return false;
        }
        World world = block.getWorld();
        Watched watched = players.computeIfAbsent(player.getUniqueId(), ignored -> new Watched());
        long millis = System.currentTimeMillis();
        record.fade(millis, now.halfLifeDays() * DAY_MILLIS);
        double before = record.score();
        Location eye = player.getEyeLocation();
        restore(player, world, engine.dug(new WorldView(world), layer(world).all(), watched.miner, record, world.getName(),
                block.getX(), block.getY(), block.getZ(), eye.getX(), eye.getY(), eye.getZ(), sight(player, watched, block), millis));
        double after = record.score();
        Listening told = listening;
        if (told != null && after > before) {
            told.scored(player.getUniqueId(), player.getName(), before, after);
        }
        return true;
    }

    /** Worked out again once a second, or for another kind of rock: it asks every tool in the hotbar. */
    private int sight(Player player, Watched watched, Block block) {
        int tick = Bukkit.getCurrentTick();
        if (watched.sightRock != block.getType() || tick - watched.sightUntil >= 0) {
            watched.sightRock = block.getType();
            watched.sightUntil = tick + SIGHT_FOR_TICKS;
            watched.distance = SightDistance.of(fastest(player, block), player.getPing());
        }
        return watched.distance;
    }

    /** With the fastest tool at hand: switching to it takes no time, and the server would hear of it too late. */
    private static double fastest(Player player, Block block) {
        BlockData data = block.getBlockData();
        float hardness = block.getType().getHardness();
        int haste = Math.max(level(player, PotionEffectType.HASTE), level(player, PotionEffectType.CONDUIT_POWER));
        AttributeInstance attribute = player.getAttribute(Attribute.BLOCK_BREAK_SPEED);
        double breakSpeed = attribute == null ? 1 : attribute.getValue();
        PlayerInventory inventory = player.getInventory();
        double best = 0;
        for (int slot = 0; slot <= 9; slot++) {
            ItemStack held = slot == 9 ? inventory.getItemInOffHand() : inventory.getItem(slot);
            ItemStack item = held == null ? ItemStack.empty() : held;
            float base = block.getDestroySpeed(item, false);
            int efficiency = base > 1 ? item.getEnchantmentLevel(Enchantment.EFFICIENCY) : 0;
            double speed = Math.max(block.getDestroySpeed(item, true), efficiency > 0 ? base + efficiency * efficiency + 1 : base);
            best = Math.max(best, SightDistance.progress(speed, haste, breakSpeed, hardness,
                    !data.requiresCorrectToolForDrops() || data.isPreferredTool(item)));
        }
        return best;
    }

    private static int level(Player player, PotionEffectType type) {
        PotionEffect effect = player.getPotionEffect(type);
        return effect == null ? 0 : effect.getAmplifier() + 1;
    }
}
