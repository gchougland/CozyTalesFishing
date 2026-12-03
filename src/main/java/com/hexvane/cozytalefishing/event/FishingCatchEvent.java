package com.hexvane.cozytalefishing.event;

import com.hexvane.cozytalefishing.fish.FishSpeciesAsset;
import com.hypixel.hytale.event.IEvent;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import javax.annotation.Nonnull;

/**
 * Fired on the event bus for every successful catch: fish, trash, treasure and monsters.
 * Listen with {@code getEventRegistry().registerGlobal(FishingCatchEvent.class, ...)}.
 */
public final class FishingCatchEvent implements IEvent<Void> {
    /** What a catch turned out to be. */
    public enum Kind {
        FISH,
        TRASH,
        TREASURE,
        MONSTER
    }

    private final PlayerRef player;
    private final FishSpeciesAsset species;
    private final boolean newSpecies;

    /** @param newSpecies whether this fish enters the player's journal for the first time, always false for other kinds */
    public FishingCatchEvent(@Nonnull PlayerRef player, @Nonnull FishSpeciesAsset species, boolean newSpecies) {
        this.player = player;
        this.species = species;
        this.newSpecies = newSpecies;
    }

    /** Dispatches a catch to every listener. */
    public static void dispatch(@Nonnull PlayerRef player, @Nonnull FishSpeciesAsset species, boolean newSpecies) {
        HytaleServer.get().getEventBus().<Void, FishingCatchEvent>dispatchFor(FishingCatchEvent.class)
            .dispatch(new FishingCatchEvent(player, species, newSpecies));
    }

    /** @return the player who made the catch */
    @Nonnull
    public PlayerRef getPlayer() {
        return player;
    }

    /** @return the species caught, with its id, item id and rarity */
    @Nonnull
    public FishSpeciesAsset getSpecies() {
        return species;
    }

    /** @return whether the catch is a fish, trash, a treasure or a monster */
    @Nonnull
    public Kind getKind() {
        if (species.isMonster()) {
            return Kind.MONSTER;
        }
        if (species.isTreasure()) {
            return Kind.TREASURE;
        }
        return species.isTrash() ? Kind.TRASH : Kind.FISH;
    }

    /** @return whether this fish enters the player's journal for the first time */
    public boolean isNewSpecies() {
        return newSpecies;
    }
}
