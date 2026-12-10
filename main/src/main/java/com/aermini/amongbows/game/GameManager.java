package com.aermini.amongbows.game;

import com.aermini.amongbows.AmongBows;
import com.aermini.amongbows.action.ActionEngine;
import com.aermini.amongbows.action.ActionBarManager;
import com.aermini.amongbows.board.ScoreboardRenderer;
import com.aermini.amongbows.config.ItemConfig;
import com.aermini.amongbows.config.LangManager;
import com.aermini.amongbows.map.GameMap;
import com.aermini.amongbows.map.SafeSpots;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Scoreboard;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public class GameManager {

    private final AmongBows plugin;
    private final LangManager lang;
    private final ItemConfig itemCfg;
    private final ActionBarManager bars;
    private final ActionEngine actions;
    private final ScoreboardRenderer board;

    private final Map<String, Game> games = new LinkedHashMap<>();
    private final Map<Game, World> runningWorlds = new HashMap<>();
    private final Map<World, String> originalRegeneration = new HashMap<>();
    private BukkitTask tickTask;
    private BukkitTask voidTask;
    private BukkitTask barTask;

    private final Map<UUID, ItemStack[]> invSnapshot = new HashMap<>();
    private final Map<UUID, ItemStack[]> armorSnapshot = new HashMap<>();
    private final Map<UUID, Location> locSnapshot = new HashMap<>();
    private final Map<UUID, GameMode> modeSnapshot = new HashMap<>();
    private final Map<UUID, Scoreboard> boardSnapshot = new HashMap<>();

    public GameManager(AmongBows plugin, LangManager lang, ItemConfig itemCfg,
                       ActionBarManager bars, ActionEngine actions, ScoreboardRenderer board) {
        this.plugin = plugin;
        this.lang = lang;
        this.itemCfg = itemCfg;
        this.bars = bars;
        this.actions = actions;
        this.board = board;
    }

    public void init() {
        for (GameMap map : plugin.configs().maps().values()) {
            Game game = new Game(plugin, map, actions, bars, board, new SafeSpots(), lang, itemCfg);
            games.put(map.id, game);
            game.setOnCleanup(() -> {
                for (GamePlayer gp : game.allPlayers()) restore(gp.uuid);
            });
        }
        tickTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> games.values().forEach(Game::tick), 20L, 20L);
        voidTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Game game : games.values()) {
                game.voidCheck();
                game.tickRelive();
            }
        }, 10L, 10L);
        barTask = Bukkit.getScheduler().runTaskTimer(plugin, bars::tick, 10L, 10L);
    }

    void disableRegeneration(Game game, World world) {
        if (world == null || runningWorlds.containsKey(game)) return;
        if (!originalRegeneration.containsKey(world)) {
            originalRegeneration.put(world, world.getGameRuleValue("naturalRegeneration"));
            world.setGameRuleValue("naturalRegeneration", "false");
        }
        runningWorlds.put(game, world);
    }

    void restoreRegeneration(Game game) {
        World world = runningWorlds.remove(game);
        if (world == null || runningWorlds.containsValue(world)) return;
        String original = originalRegeneration.remove(world);
        if (original != null) world.setGameRuleValue("naturalRegeneration", original);
    }

    public void shutdown() {
        if (tickTask != null) tickTask.cancel();
        if (voidTask != null) voidTask.cancel();
        if (barTask != null) barTask.cancel();
        for (Game game : games.values()) game.cleanup();
    }

    public Game game() {
        return games.get(plugin.configs().firstMap().id);
    }

    public Game game(String mapId) {
        return games.get(mapId);
    }

    public Game gameOf(Player p) {
        for (Game candidate : games.values()) {
            if (candidate.get(p) != null) return candidate;
        }
        return null;
    }

    public boolean join(Player p, String mapId) {
        Game current = gameOf(p);
        if (current != null) {
            p.sendMessage(current.prefix() + "你已经在游戏中了");
            return false;
        }
        Game game;
        if (mapId != null) {
            game = game(mapId);
            if (game == null) {
                p.sendMessage(game().prefix() + "未找到地图: " + mapId);
                return false;
            }
        } else {
            List<Game> available = new ArrayList<>();
            for (Game candidate : games.values()) {
                if (candidate.acceptsPlayers() && candidate.allPlayers().size() < candidate.map().playersMax) {
                    available.add(candidate);
                }
            }
            game = available.isEmpty() ? game() : available.get(ThreadLocalRandom.current().nextInt(available.size()));
        }
        if (!game.acceptsPlayers()) {
            p.sendMessage(game.prefix() + "当前对局正在进行或正在结算, 请稍后再试");
            return false;
        }
        if (game.allPlayers().size() >= game.map().playersMax) {
            p.sendMessage(game.prefix() + "房间已满");
            return false;
        }
        if (!game.join(p)) {
            p.sendMessage(game.prefix() + "房间已满");
            return false;
        }
        restore(p.getUniqueId());
        snapshot(p);
        p.getInventory().clear();
        p.getInventory().setArmorContents(null);
        p.teleport(game.spawnLoc());
        game.maybeStartCountdown();
        game.board().renderAll(game);
        return true;
    }

    public void leave(Player p) {
        disconnect(p);
        restore(p.getUniqueId());
    }

    public void onQuit(Player p) {
        disconnect(p);
    }

    private void disconnect(Player p) {
        Game game = gameOf(p);
        if (game == null) return;
        game.removePlayer(game.get(p));
        bars.clear(p.getUniqueId());
        board.forget(p.getUniqueId());
        if (game.phase() == Game.Phase.COUNTDOWN && game.allPlayers().size() < game.map().playersMin) {
            game.cancelCountdown();
        }
        game.checkWin();
        game.board().renderAll(game);
    }

    private void snapshot(Player p) {
        UUID uuid = p.getUniqueId();
        invSnapshot.put(uuid, p.getInventory().getContents());
        armorSnapshot.put(uuid, p.getInventory().getArmorContents());
        locSnapshot.put(uuid, p.getLocation().clone());
        modeSnapshot.put(uuid, p.getGameMode());
        boardSnapshot.put(uuid, p.getScoreboard());
    }

    public void restore(UUID uuid) {
        Player p = Bukkit.getPlayer(uuid);
        if (p == null || !p.isOnline()) return;
        ItemStack[] inv = invSnapshot.remove(uuid);
        if (inv == null) return;
        ItemStack[] armor = armorSnapshot.remove(uuid);
        Location loc = locSnapshot.remove(uuid);
        GameMode mode = modeSnapshot.remove(uuid);
        Scoreboard originalBoard = boardSnapshot.remove(uuid);
        p.getInventory().setContents(inv);
        if (armor != null) {
            p.getInventory().setArmorContents(armor);
        }
        if (mode != null) {
            p.setGameMode(mode);
        }
        if (loc != null) {
            p.teleport(loc);
        }
        board.forget(uuid);
        if (originalBoard != null) p.setScoreboard(originalBoard);
        p.updateInventory();
    }
}
