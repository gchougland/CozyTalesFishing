package com.hexvane.cozytalefishing.fish;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hexvane.cozytalefishing.event.FishingCatchEvent;
import com.hexvane.cozytalefishing.journal.FishCatchCelebrationPage;
import com.hexvane.cozytalefishing.integration.CozyTalesFishingIntegration;
import com.hexvane.cozytalefishing.integration.MMOSkillTreeIntegration;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

public final class FishCatchService {
    /**
     * Skews rolled size toward the minimum of {@link FishSpeciesAsset#getSizeRangeCm()}.
     * Values above 1 make larger sizes progressively rarer (2 ≈ median at 25% of the range).
     */
    private static final float SIZE_SKEW_EXPONENT = 2.0f;

    private FishCatchService() {}

    public static float rollSizeCm(@Nonnull FishSpeciesAsset species) {
        return rollSizeCm(species, SIZE_SKEW_EXPONENT);
    }

    public static float rollSizeCm(@Nonnull FishSpeciesAsset species, float skewExponent) {
        if (species.excludesFromJournal()) {
            return 0.0f;
        }
        float[] range = species.getSizeRangeCm();
        if (range.length < 2) {
            return range.length == 1 ? range[0] : 10.0f;
        }
        float min = Math.min(range[0], range[1]);
        float max = Math.max(range[0], range[1]);
        return rollSkewedSizeCm(min, max, skewExponent);
    }

    private static float rollSkewedSizeCm(float min, float max) {
        return rollSkewedSizeCm(min, max, SIZE_SKEW_EXPONENT);
    }

    private static float rollSkewedSizeCm(float min, float max, float skewExponent) {
        if (max <= min) {
            return min;
        }
        float span = max - min;
        float exponent = Math.max(0.1f, skewExponent);
        float t = (float) Math.pow(Math.random(), exponent);
        return min + t * span;
    }

    public static void notifyEscape(
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull FishSpeciesAsset species
    ) {
        PlayerRef playerRefComponent = commandBuffer.getComponent(playerRef, PlayerRef.getComponentType());
        if (playerRefComponent != null) {
            playerRefComponent.sendMessage(
                Message
                    .translation("server.cozytalefishing.catch.escape")
                    .param("fish", FishSpeciesDisplayNames.resolve(species))
            );
        }
    }

    public static void completeCatch(
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull FishSpeciesAsset species,
        float sizeCm,
        @Nullable FishShadowComponent shadow,
        @Nullable Vector3d catchPosition
    ) {
        PlayerRef playerRefComponent = commandBuffer.getComponent(playerRef, PlayerRef.getComponentType());

        if (species.isMonster()) {
            String npcRoleId = species.getNpcRoleId();
            if (npcRoleId != null && !npcRoleId.isBlank()) {
                FishMonsterSpawnService.spawnAtCatch(commandBuffer, npcRoleId, catchPosition, playerRef);
            }
            if (playerRefComponent != null) {
                playerRefComponent.sendMessage(
                    Message
                        .translation("server.cozytalefishing.catch.monster_success")
                        .param("fish", FishSpeciesDisplayNames.resolve(species))
                );
                FishingCatchEvent.dispatch(playerRefComponent, species, false);
            }
            return;
        }

        if (shadow != null && shadow.getSpecialSpotId() != null) {
            commandBuffer.getResource(SpecialFishingSpots.getResourceType()).caught(shadow);
        }

        ItemStack stack = FishItemStackFactory.forSpecies(species);
        Player.giveItem(stack, playerRef, commandBuffer);

        if (species.isTrash()) {
            if (playerRefComponent != null) {
                playerRefComponent.sendMessage(
                    Message
                        .translation("server.cozytalefishing.catch.trash_success")
                        .param("fish", FishSpeciesDisplayNames.resolve(species))
                );
                FishingCatchEvent.dispatch(playerRefComponent, species, false);
            }
            return;
        }

        if (species.isTreasure()) {
            if (playerRefComponent != null) {
                playerRefComponent.sendMessage(
                    Message
                        .translation("server.cozytalefishing.catch.treasure_success")
                        .param("fish", FishSpeciesDisplayNames.resolve(species))
                );
                FishingCatchEvent.dispatch(playerRefComponent, species, false);
            }
            return;
        }

        FishCatchRecordComponent records = commandBuffer.getComponent(playerRef, FishCatchRecordComponent.getComponentType());
        if (records == null) {
            records = new FishCatchRecordComponent();
        }
        if (playerRefComponent != null) {
            records.updateDisplayName(playerRefComponent.getUsername());
        }
        boolean newSpecies = records.discover(species.getId());
        records.incrementCatchCount(species.getId());
        boolean personalBest = records.updateLargest(species.getId(), sizeCm);
        commandBuffer.putComponent(playerRef, FishCatchRecordComponent.getComponentType(), records);

        if (playerRefComponent != null) {
            CozyTalesFishingIntegration.notifyJournalFishCaught(
                commandBuffer,
                playerRef,
                playerRefComponent,
                species,
                sizeCm,
                newSpecies
            );
            FishingCatchEvent.dispatch(playerRefComponent, species, newSpecies);
        }

        com.hexvane.cozytalefishing.leaderboard.FishingLeaderboardService.invalidate();

        FishCatchCelebrationPage.CelebrationType celebrationType = null;
        if (newSpecies) {
            celebrationType = FishCatchCelebrationPage.CelebrationType.NEW_SPECIES;
        } else if (personalBest) {
            celebrationType = FishCatchCelebrationPage.CelebrationType.NEW_RECORD;
        }

        if (playerRefComponent != null) {
            Message message =
                Message
                    .translation("server.cozytalefishing.catch.success")
                    .param("fish", FishSpeciesDisplayNames.resolve(species))
                    .param("size", String.format("%.1f", sizeCm));
            playerRefComponent.sendMessage(message);
            if (personalBest) {
                playerRefComponent.sendMessage(Message.translation("server.cozytalefishing.catch.personal_best"));
            }
            if (celebrationType != null) {
                World world = commandBuffer.getExternalData().getWorld();
                FishCatchCelebrationService.scheduleOpen(
                    world,
                    playerRefComponent,
                    playerRef,
                    species,
                    sizeCm,
                    celebrationType
                );
            }
            FishSpeciesSpawnDebug.sendCatchDiagnosticsIfEnabled(
                commandBuffer,
                playerRef,
                playerRefComponent,
                species,
                shadow,
                catchPosition
            );

            int luckExtraFish =
                MMOSkillTreeIntegration.rollExtraJournalFishCount(
                    commandBuffer,
                    playerRef,
                    FishingModConfig.get()
                );
            for (int i = 0; i < luckExtraFish; i++) {
                Player.giveItem(stack, playerRef, commandBuffer);
                records.incrementCatchCount(species.getId());
                records.updateLargest(species.getId(), sizeCm);
                CozyTalesFishingIntegration.notifyJournalFishCaught(
                    commandBuffer,
                    playerRef,
                    playerRefComponent,
                    species,
                    sizeCm,
                    false
                );
                FishingCatchEvent.dispatch(playerRefComponent, species, false);
                playerRefComponent.sendMessage(
                    Message
                        .translation("server.cozytalefishing.catch.luck_bonus_fish")
                        .param("fish", FishSpeciesDisplayNames.resolve(species))
                        .param("size", String.format("%.1f", sizeCm))
                );
            }
            if (luckExtraFish > 0) {
                commandBuffer.putComponent(playerRef, FishCatchRecordComponent.getComponentType(), records);
                com.hexvane.cozytalefishing.leaderboard.FishingLeaderboardService.invalidate();
            }
        }
    }

    public static void completeCatch(
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull FishSpeciesAsset species,
        float sizeCm
    ) {
        completeCatch(commandBuffer, playerRef, species, sizeCm, null, null);
    }

}
