package com.hexvane.cozytalefishing.event;

import com.hypixel.hytale.event.IEvent;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import javax.annotation.Nonnull;

/**
 * Fired on the event bus when a player puts a fish or a decoration into an aquarium.
 * Listen with {@code getEventRegistry().registerGlobal(AquariumStockedEvent.class, ...)}.
 */
public final class AquariumStockedEvent implements IEvent<Void> {
    private final PlayerRef player;
    private final String itemId;
    private final boolean decoration;

    /** @param decoration whether the item is a decoration rather than a fish */
    public AquariumStockedEvent(@Nonnull PlayerRef player, @Nonnull String itemId, boolean decoration) {
        this.player = player;
        this.itemId = itemId;
        this.decoration = decoration;
    }

    /** Dispatches an insertion to every listener. */
    public static void dispatch(@Nonnull PlayerRef player, @Nonnull String itemId, boolean decoration) {
        HytaleServer.get().getEventBus().<Void, AquariumStockedEvent>dispatchFor(AquariumStockedEvent.class)
            .dispatch(new AquariumStockedEvent(player, itemId, decoration));
    }

    /** @return the player who stocked the aquarium */
    @Nonnull
    public PlayerRef getPlayer() {
        return player;
    }

    /** @return the id of the item put in */
    @Nonnull
    public String getItemId() {
        return itemId;
    }

    /** @return whether the item is a decoration rather than a fish */
    public boolean isDecoration() {
        return decoration;
    }
}
