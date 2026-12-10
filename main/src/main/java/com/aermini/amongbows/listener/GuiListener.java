package com.aermini.amongbows.listener;

import com.aermini.amongbows.AmongBows;
import com.aermini.amongbows.game.Game;
import com.aermini.amongbows.game.GamePlayer;
import com.aermini.amongbows.game.PlayerState;
import com.aermini.amongbows.utils.GameItems;
import com.aermini.amongbows.module.DropModule;
import com.aermini.amongbows.module.GuessModule;
import com.aermini.amongbows.module.SkillModule;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;

public class GuiListener implements Listener {

    private final AmongBows plugin;

    public GuiListener(AmongBows plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player)) return;
        Game owner = DropModule.chestOwner(event.getInventory().getHolder());
        if (owner != null && plugin.manager().gameOf((Player) event.getPlayer()) != owner) event.setCancelled(true);
    }

    @EventHandler
    public void onTransfer(InventoryMoveItemEvent event) {
        Game source = DropModule.chestOwner(event.getSource().getHolder());
        Game destination = DropModule.chestOwner(event.getDestination().getHolder());
        if (source != destination) event.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player p = (Player) event.getWhoClicked();
        Game game = plugin.manager().gameOf(p);
        Game chestRoom = DropModule.chestOwner(event.getView().getTopInventory().getHolder());
        if (chestRoom != null && game != chestRoom) {
            event.setCancelled(true);
            return;
        }
        if (game == null) return;
        GamePlayer gp = game.get(p);
        int hotbar = event.getHotbarButton();
        if (GameItems.TEMP_ARROW.equals(GameItems.oidOf(event.getCurrentItem()))
            || GameItems.TEMP_ARROW.equals(GameItems.oidOf(event.getCursor()))
            || (hotbar >= 0 && GameItems.TEMP_ARROW.equals(GameItems.oidOf(p.getInventory().getItem(hotbar))))) {
            event.setCancelled(true);
            return;
        }
        String title = event.getView().getTopInventory() != null ? event.getView().getTitle() : "";
        if (SkillModule.GUI_TITLE.equals(title)) {
            game.skills().onClick(event);
            return;
        }
        if (GuessModule.TITLE_TARGET.equals(title) || GuessModule.TITLE_TEAM.equals(title)) {
            game.guess().onClick(event);
            return;
        }
        if (!event.isCancelled() && chestRoom == game
            && event.getRawSlot() >= 0 && event.getRawSlot() < event.getView().getTopInventory().getSize()) {
            ItemStack stack = event.getCurrentItem();
            String oid = GameItems.oidOf(stack);
            if (GameItems.SKILLPACK.equals(oid) || GameItems.ARROWPACK.equals(oid)) {
                event.setCancelled(true);
                if (gp.state != PlayerState.LIVE) return;
                int amount;
                switch (event.getAction()) {
                    case PICKUP_HALF:
                        amount = (stack.getAmount() + 1) / 2;
                        break;
                    case PICKUP_ALL:
                    case MOVE_TO_OTHER_INVENTORY:
                    case HOTBAR_SWAP:
                    case HOTBAR_MOVE_AND_READD:
                        amount = stack.getAmount();
                        break;
                    default:
                        return;
                }
                if (amount == stack.getAmount()) {
                    event.setCurrentItem(null);
                } else {
                    stack.setAmount(stack.getAmount() - amount);
                    event.setCurrentItem(stack);
                }
                game.drops().redeemPack(p, gp, oid, amount);
                return;
            }
        }
        if (event.getSlotType() == InventoryType.SlotType.ARMOR) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        Game game = plugin.manager().gameOf((Player) event.getWhoClicked());
        Game chestRoom = DropModule.chestOwner(event.getView().getTopInventory().getHolder());
        if (chestRoom != null && game != chestRoom) {
            event.setCancelled(true);
            return;
        }
        if (game == null) return;
        if (GameItems.TEMP_ARROW.equals(GameItems.oidOf(event.getOldCursor()))) {
            event.setCancelled(true);
            return;
        }
        for (int slot : event.getRawSlots()) {
            if (slot >= 5 && slot <= 8) {
                event.setCancelled(true);
                return;
            }
        }
    }
}
