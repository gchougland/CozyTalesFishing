package com.hexvane.cozytalefishing.leaderboard;

import com.hexvane.cozytalefishing.fish.FishCatchRecordComponent;
import com.hexvane.cozytalefishing.fish.FishScoreCalculator;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Builds the fishing leaderboard without blocking a world thread.
 *
 * <p>Offline players' saves are loaded asynchronously and their entries are kept in {@link #knownEntries}: a player's
 * catch records only change while they are online, and online players are re-read on their own world's thread on every
 * rebuild (which also refreshes their cached entry for when they log off). Disk is therefore read at most once per
 * offline player per server run.
 */
public final class FishingLeaderboardService {
    private static final AtomicBoolean loading = new AtomicBoolean(false);

    private static final Map<UUID, LeaderboardSnapshot.RawLeaderboardEntry> knownEntries = new ConcurrentHashMap<>();

    private static volatile LeaderboardSnapshot cachedSnapshot;

    private FishingLeaderboardService() {}

    public static void invalidate() {
        cachedSnapshot = null;
    }

    @Nullable
    public static LeaderboardSnapshot getCachedSnapshot() {
        return cachedSnapshot;
    }

    public static boolean isLoading() {
        return loading.get();
    }

    /**
     * Rebuilds the snapshot in the background. {@code onComplete} may run on any thread (a storage thread, or a world
     * thread), so callers must hop to their own world before touching entities or UI.
     */
    public static void requestRebuild(@Nonnull World world, @Nullable Runnable onComplete) {
        if (!loading.compareAndSet(false, true)) {
            return;
        }
        CompletableFuture<LeaderboardSnapshot> build;
        try {
            build = buildSnapshot();
        } catch (RuntimeException e) {
            build = CompletableFuture.failedFuture(e);
        }
        build.whenComplete(
            (snapshot, error) -> {
                if (snapshot != null) {
                    cachedSnapshot = snapshot;
                } else if (cachedSnapshot == null) {
                    cachedSnapshot = LeaderboardSnapshot.empty();
                }
                loading.set(false);
                if (onComplete != null) {
                    onComplete.run();
                }
            }
        );
    }

    @Nonnull
    private static CompletableFuture<LeaderboardSnapshot> buildSnapshot() {
        Set<UUID> playerUuids;
        try {
            playerUuids = Universe.get().getPlayerStorage().getPlayers();
        } catch (IOException e) {
            return CompletableFuture.failedFuture(e);
        }
        List<CompletableFuture<LeaderboardSnapshot.RawLeaderboardEntry>> futures = new ArrayList<>(playerUuids.size());
        for (UUID playerUuid : playerUuids) {
            futures.add(loadRawEntry(playerUuid).exceptionally(error -> knownEntries.get(playerUuid)));
        }
        return CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new))
            .thenApply(
                ignored -> {
                    List<LeaderboardSnapshot.RawLeaderboardEntry> raw = new ArrayList<>();
                    for (CompletableFuture<LeaderboardSnapshot.RawLeaderboardEntry> future : futures) {
                        LeaderboardSnapshot.RawLeaderboardEntry entry = future.join();
                        if (entry != null && (entry.totalScore() > 0 || entry.bestCatchScore() > 0 || entry.totalCaught() > 0)) {
                            raw.add(entry);
                        }
                    }
                    return LeaderboardSnapshot.from(raw);
                }
            );
    }

    @Nonnull
    private static CompletableFuture<LeaderboardSnapshot.RawLeaderboardEntry> loadRawEntry(@Nonnull UUID playerUuid) {
        PlayerRef online = Universe.get().getPlayer(playerUuid);
        if (online != null) {
            Ref<EntityStore> ref = online.getReference();
            if (ref != null && ref.isValid()) {
                World playerWorld = ref.getStore().getExternalData().getWorld();
                return CompletableFuture.supplyAsync(() -> readOnline(playerUuid, ref), playerWorld);
            }
        }

        LeaderboardSnapshot.RawLeaderboardEntry known = knownEntries.get(playerUuid);
        if (known != null) {
            return CompletableFuture.completedFuture(known);
        }
        return Universe.get()
            .getPlayerStorage()
            .load(playerUuid)
            .thenApply(
                holder -> {
                    LeaderboardSnapshot.RawLeaderboardEntry entry = toRawEntry(playerUuid, holder);
                    if (entry != null) {
                        // Never overwrite an entry read from the live player while this load was in flight.
                        LeaderboardSnapshot.RawLeaderboardEntry raced = knownEntries.putIfAbsent(playerUuid, entry);
                        return raced != null ? raced : entry;
                    }
                    return null;
                }
            );
    }

    /** Runs on the player's world thread. */
    @Nullable
    private static LeaderboardSnapshot.RawLeaderboardEntry readOnline(@Nonnull UUID playerUuid, @Nonnull Ref<EntityStore> ref) {
        if (!ref.isValid()) {
            return knownEntries.get(playerUuid);
        }
        Store<EntityStore> store = ref.getStore();
        FishCatchRecordComponent records = store.getComponent(ref, FishCatchRecordComponent.getComponentType());
        LeaderboardSnapshot.RawLeaderboardEntry entry = toRawEntry(playerUuid, records);
        knownEntries.put(playerUuid, entry);
        return entry;
    }

    @Nullable
    private static LeaderboardSnapshot.RawLeaderboardEntry toRawEntry(
        @Nonnull UUID playerUuid,
        @Nullable Holder<EntityStore> holder
    ) {
        if (holder == null) {
            return null;
        }
        FishCatchRecordComponent records = holder.getComponent(FishCatchRecordComponent.getComponentType());
        return toRawEntry(playerUuid, records);
    }

    @Nonnull
    private static LeaderboardSnapshot.RawLeaderboardEntry toRawEntry(
        @Nonnull UUID playerUuid,
        @Nullable FishCatchRecordComponent records
    ) {
        if (records == null) {
            return new LeaderboardSnapshot.RawLeaderboardEntry(playerUuid, "", 0, 0, 0, null, 0.0f);
        }
        FishScoreCalculator.BestCatch bestCatch = FishScoreCalculator.findBestCatch(records);
        return new LeaderboardSnapshot.RawLeaderboardEntry(
            playerUuid,
            records.getLeaderboardDisplayName(),
            FishScoreCalculator.totalScore(records),
            FishScoreCalculator.bestCatchScore(records),
            records.getTotalCatchCount(),
            bestCatch != null ? bestCatch.speciesId() : null,
            bestCatch != null ? bestCatch.sizeCm() : 0.0f
        );
    }
}
