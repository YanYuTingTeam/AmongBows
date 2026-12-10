package com.aermini.amongbows.module;

import com.aermini.amongbows.game.Game;
import com.aermini.amongbows.game.GamePlayer;
import com.aermini.amongbows.game.MarkType;
import com.aermini.amongbows.utils.BlockCompat;
import com.aermini.amongbows.utils.GameItems;
import com.aermini.amongbows.utils.msg;
import org.bukkit.Effect;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.Location;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.metadata.Metadatable;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.Map;

public class DropModule {

    private static final String[] OIDS = {
        GameItems.ARROWPACK, GameItems.SKILLPACK, GameItems.HEAL, GameItems.GAPPLE,
        GameItems.CLUEBOOK, GameItems.SCROLL, GameItems.AMULET
    };
    private static final int[] WEIGHTS = {20, 20, 15, 15, 10, 10, 10};
    private static final int WEIGHT_SUM = 100;

    private static final String OWNER_KEY = "AmongBowsRoom";
    private final Game game;
    private final Set<Item> groundItems = new HashSet<>();
    private final Set<Block> supplyChests = new HashSet<>();

    public DropModule(Game game) {
        this.game = game;
    }

    public void track(Item item) {
        item.setMetadata(OWNER_KEY, new FixedMetadataValue(game.plugin(), game));
        groundItems.add(item);
    }

    public void trackChest(Block block) {
        block.setMetadata(OWNER_KEY, new FixedMetadataValue(game.plugin(), game));
        supplyChests.add(block);
    }

    public static Game owner(Metadatable object) {
        for (MetadataValue value : object.getMetadata(OWNER_KEY)) {
            if (value.value() instanceof Game) {
                Game room = (Game) value.value();
                if (value.getOwningPlugin() == room.plugin()) return room;
            }
        }
        return null;
    }

    public static Game chestOwner(InventoryHolder holder) {
        if (holder instanceof Chest) return owner(((Chest) holder).getBlock());
        if (holder instanceof DoubleChest) {
            DoubleChest chest = (DoubleChest) holder;
            Game left = chestOwner(chest.getLeftSide());
            return left == null ? chestOwner(chest.getRightSide()) : left;
        }
        return null;
    }

    public void reset() {
        for (Item item : groundItems) {
            if (item.isValid()) item.remove();
        }
        groundItems.clear();
        for (Block block : supplyChests) {
            if (owner(block) != game) continue;
            block.removeMetadata(OWNER_KEY, game.plugin());
            if (block.getType() == Material.CHEST) {
                ((Chest) block.getState()).getBlockInventory().clear();
                block.setType(Material.AIR);
            }
        }
        supplyChests.clear();
    }

    public void giveArrows(Player p, int amount) {
        for (ItemStack rest : p.getInventory().addItem(new ItemStack(Material.ARROW, amount)).values()) {
            track(p.getWorld().dropItemNaturally(p.getLocation(), rest));
        }
    }

    public void dropWave(long now) {
        groundItems.removeIf(item -> !item.isValid());
        int count = 3 + game.random().nextInt(3);
        Map<String, Object> positions = new LinkedHashMap<>();
        Map<String, Object> items = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            Location loc = game.randomSafeSpot();
            if (loc == null) continue;
            String oid = pick();
            ItemStack stack = create(oid);
            if (stack == null) continue;
            Item entity = loc.getWorld().dropItem(loc.add(0, 0.3, 0), stack);
            track(entity);
            boolean rare = isRare(oid);
            if (rare) {
                applyGlow(entity);
            }
            positions.put(String.valueOf(i + 1), loc.getX() + "," + loc.getY() + "," + loc.getZ());
            Map<String, Object> itemArgs = new LinkedHashMap<>(game.itemArgs(oid));
            itemArgs.put("amount", 1);
            items.put(String.valueOf(i + 1), itemArgs);
        }
        Map<String, Object> args = game.baseArgs();
        args.put("position", positions);
        args.put("quantity", positions.size());
        args.put("items", items);
        long at = System.currentTimeMillis();
        game.actions().firePlanned("game-refresh_item", () -> args, game, null, null, at);
    }

    public void redeemPack(Player player, GamePlayer gp, String oid, int amount) {
        if (GameItems.SKILLPACK.equals(oid)) {
            gp.personalPoints = Math.min(10, gp.personalPoints + amount);
            if (gp.team != null) gp.team.points += amount;
            player.sendMessage(game.prefix() + msg.t("&d技能点包: &f个人技能点+" + amount + ", 队伍技能点+" + amount));
        } else if (GameItems.ARROWPACK.equals(oid)) {
            giveArrows(player, amount * 3);
            player.sendMessage(game.prefix() + msg.t("&f箭矢包: &a+" + (amount * 3) + "支箭"));
        } else {
            return;
        }
        gp.mark(MarkType.GETITEM, 3000L);
        game.firePickup(gp, oid);
    }

    private String pick() {
        int roll = game.random().nextInt(WEIGHT_SUM);
        int acc = 0;
        for (int i = 0; i < OIDS.length; i++) {
            acc += WEIGHTS[i];
            if (roll < acc) return OIDS[i];
        }
        return OIDS[0];
    }

    private ItemStack create(String oid) {
        switch (oid) {
            case GameItems.HEAL: return GameItems.heal(1);
            case GameItems.GAPPLE: return GameItems.gapple();
            case GameItems.CLUEBOOK: return GameItems.cluebook();
            case GameItems.SCROLL: return GameItems.scroll();
            case GameItems.AMULET: return GameItems.amulet();
            case GameItems.SKILLPACK: return GameItems.skillpack();
            case GameItems.ARROWPACK: return GameItems.arrowpack();
            default: return null;
        }
    }

    private boolean isRare(String oid) {
        return oid.equals(GameItems.CLUEBOOK) || oid.equals(GameItems.SCROLL) || oid.equals(GameItems.AMULET);
    }

    private void applyGlow(Item entity) {
        boolean ok = BlockCompat.compat().setGlowing(entity, true);
        if (!ok) {
            new BukkitRunnable() {
                int left = 30;

                @Override
                public void run() {
                    if (!entity.isValid() || left-- <= 0) {
                        cancel();
                        return;
                    }
                    Location loc = entity.getLocation();
                    loc.getWorld().playEffect(loc, Effect.HAPPY_VILLAGER, 0);
                }
            }.runTaskTimer(game.plugin(), 0L, 10L);
        } else {
            game.plugin().getServer().getScheduler().runTaskLater(game.plugin(), () -> {
                if (entity.isValid()) {
                    BlockCompat.compat().setGlowing(entity, false);
                }
            }, 300L);
        }
    }
}
