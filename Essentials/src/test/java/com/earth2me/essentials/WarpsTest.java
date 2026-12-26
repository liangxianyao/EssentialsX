package com.earth2me.essentials;

import com.earth2me.essentials.commands.WarpNotFoundException;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

public class WarpsTest {
    @TempDir
    Path data;
    private World world;
    private Essentials ess;
    private ServerMock server;
    private Path folder;

    @BeforeEach
    public void setUp() throws Exception {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("warp-test");
        Essentials.TESTING = true;
        ess = MockBukkit.load(Essentials.class);
        folder = Files.createDirectory(data.resolve("warps"));
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    private String point(final String name, final int x) {
        return "  '" + name + "':\n    world: " + world.getUID() + "\n    x: " + x + "\n    y: 65\n    z: -42\n";
    }

    private Path write(final String file, final String yaml) throws Exception {
        return Files.write(folder.resolve(file), yaml.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void groupedRoundTripPreservesSiblingsNamesAndOwners() throws Exception {
        final UUID originalOwner = UUID.randomUUID();
        final Path group = write("人界.yml", "warps:\n" + point("塔.A", 1) + point("城堡", 2) + "    lastowner: " + originalOwner + "\n");
        final Warps store = new Warps(data.toFile());
        final User owner = ess.getUser(server.addPlayer("owner"));
        final Location next = new Location(world, 13.25, 68, -7.5, 15, -20);
        assertEquals(2, store.getCount());
        store.setWarp(owner, "塔.a", next);
        store.setWarp("另一点", next);
        store.reloadConfig();
        assertEquals(next, store.getWarp("塔.A"));
        assertTrue(store.getList().contains("塔.A"));
        assertEquals(owner.getBase().getUniqueId(), store.getLastOwner("塔.a"));
        assertEquals(originalOwner, store.getLastOwner("城堡"));
        assertEquals(2.0, store.getWarp("城堡").getX());
        assertEquals(next, store.getWarp("另一点"));
        store.removeWarp("塔.a");
        store.reloadConfig();
        assertThrows(WarpNotFoundException.class, () -> store.getWarp("塔.A"));
        assertEquals(2, store.getCount());
        assertEquals(originalOwner, store.getLastOwner("城堡"));
        store.removeWarp("城堡");
        store.reloadConfig();
        assertTrue(Files.isRegularFile(group));
        assertEquals(1, store.getCount());
        store.removeWarp("另一点");
        store.reloadConfig();
        assertTrue(store.isEmpty());
    }

    @Test
    public void conflictsDisableOnlyAmbiguousNamesUntilFixed() throws Exception {
        final Path legacy = write("旧.yml", "name: Twin\nworld: " + world.getUID() + "\nx: 3\ny: 64\nz: 5\n");
        write("分组.yml", "warps:\n" + point("TWIN", 2) + point("好点", 4) + "  坏点: {world: test, x: invalid, y: 3}\n");
        final Warps store = new Warps(data.toFile());
        assertEquals(1, store.getCount());
        assertTrue(store.isWarp("好点"));
        assertFalse(store.isWarp("twin"));
        assertThrows(Exception.class, () -> store.setWarp("Twin", new Location(world, 1, 2, 3)));
        assertThrows(Exception.class, () -> store.removeWarp("Twin"));
        Files.delete(legacy);
        store.reloadConfig();
        assertEquals(2.0, store.getWarp("twin").getX());
        assertFalse(store.isWarp("坏点"));
    }

    @Test
    public void unloadedWorldIsResolvedAtLookupNotDuringIndexing() throws Exception {
        write("延迟.yml", "warps:\n  稍后加载: {world: later, x: 1, y: 65, z: 2}\n");
        final Warps store = new Warps(data.toFile());
        assertTrue(store.isWarp("稍后加载"));
        assertThrows(WarpNotFoundException.class, () -> store.getWarp("稍后加载"));
        final World later = server.addSimpleWorld("later");
        assertEquals(later, store.getWarp("稍后加载").getWorld());
    }
}
