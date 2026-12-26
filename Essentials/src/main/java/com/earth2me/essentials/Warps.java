package com.earth2me.essentials;

import com.earth2me.essentials.adventure.AdventureUtil;
import com.earth2me.essentials.commands.WarpNotFoundException;
import com.earth2me.essentials.config.EssentialsConfiguration;
import com.earth2me.essentials.config.entities.LazyLocation;
import com.earth2me.essentials.utils.StringUtil;
import net.ess3.api.InvalidNameException;
import net.ess3.api.TranslatableException;
import org.bukkit.Location;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.logging.Level;

import static com.earth2me.essentials.I18n.tlLiteral;

public class Warps implements IConf, net.ess3.api.IWarps {
    private final Map<String, WarpEntry> warpPoints = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Set<String> conflicts = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    private final File warpsFolder;

    public Warps(final File dataFolder) {
        warpsFolder = new File(dataFolder, "warps");
        if (!warpsFolder.exists()) {
            warpsFolder.mkdirs();
        }
        reloadConfig();
    }

    private static final class WarpEntry {
        final EssentialsConfiguration file;
        final String groupKey;

        WarpEntry(final EssentialsConfiguration file, final String groupKey) {
            this.file = file;
            this.groupKey = groupKey;
        }

        CommentedConfigurationNode node(final CommentedConfigurationNode root) {
            return groupKey == null ? root : root.node("warps", groupKey);
        }
    }

    @Override
    public synchronized boolean isEmpty() {
        return warpPoints.isEmpty();
    }

    @Override
    public synchronized boolean isWarp(final String name) {
        return warpPoints.containsKey(name);
    }

    @Override
    public synchronized Collection<String> getList() {
        return new ArrayList<>(warpPoints.keySet());
    }

    private CommentedConfigurationNode findNode(final String name) throws WarpNotFoundException {
        final WarpEntry entry = warpPoints.get(name);
        if (entry == null) {
            throw new WarpNotFoundException();
        }
        return entry.node(entry.file.getRootNode());
    }

    @Override
    public synchronized Location getWarp(final String warp) throws WarpNotFoundException {
        final CommentedConfigurationNode node = findNode(warp);
        try {
            final LazyLocation stored = node.get(LazyLocation.class);
            final Location location = stored == null ? null : stored.location();
            if (location != null) {
                return location;
            }
        } catch (final SerializationException ex) {
            Essentials.getWrappedLogger().log(Level.WARNING, "Invalid warp: " + warp, ex);
        }
        throw new WarpNotFoundException();
    }

    @Override
    public void setWarp(final String name, final Location loc) throws Exception {
        setWarp(null, name, loc);
    }

    @Override
    public synchronized void setWarp(final IUser user, final String name, final Location loc) throws Exception {
        if (conflicts.contains(name)) {
            throw new TranslatableException("similarWarpExist");
        }
        WarpEntry entry = warpPoints.get(name);
        if (entry == null) {
            final File path = new File(warpsFolder, StringUtil.sanitizeFileName(name) + ".yml");
            if (path.exists()) {
                throw new TranslatableException("similarWarpExist");
            }
            final EssentialsConfiguration file = new EssentialsConfiguration(path);
            file.load();
            entry = new WarpEntry(file, null);
        }

        final CommentedConfigurationNode next = entry.file.getRootNode().copy();
        final CommentedConfigurationNode point = entry.node(next);
        point.set(LazyLocation.class, LazyLocation.fromLocation(loc));
        if (entry.groupKey == null) {
            point.node("name").set(name);
        }
        if (user != null) {
            point.node("lastowner").set(user.getBase().getUniqueId().toString());
        }
        entry.file.saveSnapshot(next);
        warpPoints.put(name, entry);
    }

    @Override
    public synchronized UUID getLastOwner(final String warp) throws WarpNotFoundException {
        final String value = findNode(warp).node("lastowner").getString();
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }

    @Override
    public synchronized void removeWarp(final String name) throws Exception {
        final WarpEntry entry = warpPoints.get(name);
        if (entry == null) {
            throw new TranslatableException("warpNotExist");
        }
        if (entry.groupKey == null) {
            if (!entry.file.getFile().delete()) {
                throw new TranslatableException("warpDeleteError");
            }
        } else {
            final CommentedConfigurationNode next = entry.file.getRootNode().copy();
            next.node("warps").removeChild(entry.groupKey);
            entry.file.saveSnapshot(next);
        }
        warpPoints.remove(name);
    }

    @Override
    public final synchronized void reloadConfig() {
        final File[] files = warpsFolder.listFiles(file -> file.isFile() && file.getName().endsWith(".yml"));
        if (files == null) {
            Essentials.getWrappedLogger().warning("Cannot list warps: " + warpsFolder);
            return;
        }
        warpPoints.clear();
        conflicts.clear();
        for (final File path : files) {
            try {
                final EssentialsConfiguration file = new EssentialsConfiguration(path);
                file.load();
                final CommentedConfigurationNode root = file.getRootNode();
                final CommentedConfigurationNode group = root.node("warps");
                if (group.virtual()) {
                    final String name = file.getString("name", null);
                    if (name != null && file.hasProperty("world")) {
                        register(name, new WarpEntry(file, null));
                    }
                } else if (!group.isMap() || !root.node("world").virtual() || !root.node("name").virtual()) {
                    Essentials.getWrappedLogger().warning("Invalid or mixed warp file: " + path);
                } else {
                    for (final Map.Entry<Object, CommentedConfigurationNode> child : group.childrenMap().entrySet()) {
                        final Object key = child.getKey();
                        if (!(key instanceof String) || ((String) key).trim().isEmpty() || !validGroupPoint(child.getValue())) {
                            Essentials.getWrappedLogger().warning("Invalid warp entry: " + path + " / " + key);
                            continue;
                        }
                        register((String) key, new WarpEntry(file, (String) key));
                    }
                }
            } catch (final Exception ex) {
                Essentials.getWrappedLogger().log(Level.WARNING, AdventureUtil.getAdventureFacet().miniToLegacy(tlLiteral("loadWarpError", path.getName())), ex);
            }
        }
    }

    private static boolean validGroupPoint(final CommentedConfigurationNode point) {
        return !point.node("world").getString("").trim().isEmpty()
                && Double.isFinite(point.node("x").getDouble(Double.NaN))
                && Double.isFinite(point.node("y").getDouble(Double.NaN))
                && Double.isFinite(point.node("z").getDouble(Double.NaN))
                && Float.isFinite(point.node("yaw").getFloat(0))
                && Float.isFinite(point.node("pitch").getFloat(0));
    }

    private void register(final String name, final WarpEntry entry) {
        if (conflicts.contains(name)) {
            Essentials.getWrappedLogger().warning("Additional duplicate warp: " + name + " in " + entry.file.getFile());
            return;
        }
        final WarpEntry previous = warpPoints.put(name, entry);
        if (previous != null) {
            warpPoints.remove(name);
            conflicts.add(name);
            Essentials.getWrappedLogger().warning("Disabled duplicate warp: " + name + " in " + previous.file.getFile() + " and " + entry.file.getFile());
        }
    }

    /**
     * @deprecated This method relates to the abandoned 3.x storage refactor and is not implemented.
     */
    @Override
    @Deprecated
    public File getWarpFile(final String name) throws InvalidNameException {
        throw new UnsupportedOperationException("Not supported yet.");
    }

    @Override
    public synchronized int getCount() {
        return warpPoints.size();
    }
}
