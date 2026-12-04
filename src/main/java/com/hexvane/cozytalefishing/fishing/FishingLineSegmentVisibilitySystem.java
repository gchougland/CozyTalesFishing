package com.hexvane.cozytalefishing.fishing;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityVisibilityFilter;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * Hides third-person string segments from the line owner and first-person segments from all other
 * viewers so each client sees a chain anchored at the correct rod tip for their role.
 * <p>
 * Not registered: every segment is {@link LineSegmentAudience#THIRD_PERSON_WORLD} today, so registering this would hide
 * the owner's own line from them. Kept for when first-person segments exist. 0.8 replaced the tracker's
 * find-visible group with {@link EntityVisibilityFilter}, registered like any other entity store system.
 */
public final class FishingLineSegmentVisibilitySystem extends EntityVisibilityFilter {
    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return FishingLineSegmentComponent.getComponentType();
    }

    @Override
    public boolean appliesTo(
        @Nonnull ArchetypeChunk<EntityStore> viewerChunk,
        int viewerIndex,
        @Nonnull CommandBuffer<EntityStore> commandBuffer
    ) {
        return viewerChunk.getComponent(viewerIndex, UUIDComponent.getComponentType()) != null;
    }

    @Override
    public boolean isHidden(
        @Nonnull ArchetypeChunk<EntityStore> viewerChunk,
        int viewerIndex,
        @Nonnull Ref<EntityStore> targetRef,
        @Nonnull CommandBuffer<EntityStore> commandBuffer
    ) {
        UUIDComponent viewerUuid = viewerChunk.getComponent(viewerIndex, UUIDComponent.getComponentType());
        FishingLineSegmentComponent segment =
            commandBuffer.getComponent(targetRef, FishingLineSegmentComponent.getComponentType());
        if (viewerUuid == null || segment == null) {
            return false;
        }
        UUID viewerId = viewerUuid.getUuid();
        UUID ownerId = segment.getLineOwnerUuid();
        LineSegmentAudience audience = segment.getAudience();
        return (audience == LineSegmentAudience.THIRD_PERSON_WORLD && ownerId.equals(viewerId))
            || (audience == LineSegmentAudience.FIRST_PERSON_OWNER && !ownerId.equals(viewerId));
    }
}
