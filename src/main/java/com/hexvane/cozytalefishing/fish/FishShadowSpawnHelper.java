package com.hexvane.cozytalefishing.fish;

import com.hexvane.cozytalefishing.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.builtin.weather.resources.WeatherResource;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.environment.config.Environment;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.worldgen.IWorldGen;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.builtin.worldgen.chunk.ChunkGenerator;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

public final class FishShadowSpawnHelper {
    /** Small offset below the top face of the surface water block (keeps shadows under ripples). */
    public static final double SURFACE_Y_OFFSET = 0.1;

    private static final Pattern ZONE_PREFIX_PATTERN = Pattern.compile("zone(\\d+)", Pattern.CASE_INSENSITIVE);

    public enum EnvironmentMatchMode {
        /** Require world zone, environment index, and biome rules. */
        STRICT,
        /** Require world zone only (used when no species match strict rules). */
        ZONE_ONLY
    }

    private FishShadowSpawnHelper() {}

    public static double waterSurfaceWorldY(int waterBlockY) {
        return waterBlockY + 1.0 + SURFACE_Y_OFFSET;
    }

    public static int findSurfaceWaterBlockY(@Nonnull World world, int x, int z) {
        return findSurfaceWaterBlockYNear(world, x, z, Double.POSITIVE_INFINITY);
    }

    /**
     * Finds the surface block of the water column nearest {@code referenceWorldY}.
     * When multiple disconnected columns share the same XZ (e.g. cave pool under ocean),
     * prefers the column containing the reference height, otherwise the closest surface.
     */
    public static int findSurfaceWaterBlockYNear(@Nonnull World world, int x, int z, double referenceWorldY) {
        WaterColumn column = findWaterColumnAt(world, x, z, 1, referenceWorldY, FishFluidHelper.ColumnFluid.WATER);
        return column != null ? column.surfaceY() : -1;
    }

    public static int findSurfaceFluidBlockYNear(
        @Nonnull World world,
        int x,
        int z,
        double referenceWorldY,
        @Nonnull FishFluidHelper.ColumnFluid fluid
    ) {
        WaterColumn column = findWaterColumnAt(world, x, z, 1, referenceWorldY, fluid);
        return column != null ? column.surfaceY() : -1;
    }

    /**
     * Finds the fishable water or lava column whose surface is nearest {@code referenceWorldY}.
     */
    @Nullable
    public static WaterColumn findFishableFluidColumnNear(
        @Nonnull World world,
        int x,
        int z,
        double referenceWorldY,
        int minDepth
    ) {
        return findWaterColumnAt(world, x, z, minDepth, referenceWorldY, null);
    }

    @Nonnull
    public static WaterBodyType classifyWaterBodyForColumn(
        @Nonnull World world,
        @Nonnull WaterColumn column,
        @Nonnull WaterBodyClassifier.Context classifyContext,
        int environmentIndex
    ) {
        if (column.fluid().isLava()) {
            return WaterBodyType.Lava;
        }
        if (column.fluid().isRegistered()) {
            return WaterBodyType.Pond;
        }
        WaterBodyType bodyType =
            WaterBodyClassifier.classify(
                world,
                column.blockX(),
                column.surfaceY(),
                column.blockZ(),
                classifyContext,
                environmentIndex
            );
        if (bodyType == null) {
            bodyType =
                WaterBodyClassifier.isOceanEnvironmentForSpawn(environmentIndex)
                    ? WaterBodyType.Ocean
                    : WaterBodyType.Pond;
        }
        return bodyType;
    }

    public static void snapShadowToWaterSurface(@Nullable World world, @Nonnull Vector3d position) {
        snapShadowToFluidSurface(world, position, WaterBodyType.Pond);
    }

    public static void snapShadowToFluidSurface(
        @Nullable World world,
        @Nonnull Vector3d position,
        @Nonnull WaterBodyType bodyType
    ) {
        snapShadowToFluidSurface(world, position, FishFluidHelper.columnFluidFor(bodyType));
    }

    public static void snapShadowToFluidSurface(
        @Nullable World world,
        @Nonnull Vector3d position,
        @Nonnull FishFluidHelper.ColumnFluid fluid
    ) {
        if (world == null) {
            return;
        }
        int x = (int) Math.floor(position.x);
        int z = (int) Math.floor(position.z);
        int surfaceY = findSurfaceFluidBlockYNear(world, x, z, position.y, fluid);
        if (surfaceY >= 0) {
            position.y = waterSurfaceWorldY(surfaceY);
        }
    }

    @Nullable
    public static SpawnResult spawnRandomNearPlayer(
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull World world
    ) {
        SpawnBatchResult batch = spawnNearPlayer(store, playerRef, world, null, 1);
        if (batch == null || batch.spawned() == 0 || batch.results().isEmpty()) {
            return null;
        }
        return batch.results().getFirst();
    }

    @Nullable
    public static SpawnBatchResult spawnNearPlayer(
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull World world,
        @Nullable FishSpeciesAsset species,
        int count
    ) {
        TransformComponent transform = store.getComponent(playerRef, TransformComponent.getComponentType());
        if (transform == null) {
            return null;
        }

        int requested = Math.max(1, Math.min(count, 32));
        List<FishSpeciesAsset> allSpecies = FishSpeciesRegistry.getAllSpecies();
        if (allSpecies.isEmpty()) {
            return new SpawnBatchResult(requested, 0, List.of());
        }

        Vector3d playerPos = transform.getPosition();
        List<SpawnResult> results = new ArrayList<>();
        for (int attempt = 0; attempt < requested; attempt++) {
            FishSpeciesAsset spawnSpecies = species;
            if (spawnSpecies == null) {
                spawnSpecies = allSpecies.get((int) (Math.random() * allSpecies.size()));
            }

            WaterColumn column = findWaterColumnForSpawnAttempt(world, playerPos, 16, attempt);
            if (column == null) {
                continue;
            }

            int blockX = column.blockX();
            int blockZ = column.blockZ();
            WaterBodyType bodyType;
            if (column.fluid().isLava()) {
                bodyType = WaterBodyType.Lava;
            } else if (column.fluid().isRegistered()) {
                bodyType = WaterBodyType.Pond;
            } else {
                bodyType =
                    WaterBodyClassifier.classify(
                        world,
                        blockX,
                        column.surfaceY(),
                        blockZ,
                        new WaterBodyClassifier.Context(2)
                    );
                if (bodyType == null) {
                    bodyType = WaterBodyType.Pond;
                }
            }

            float[] scaleRange = spawnSpecies.getShadowScaleRange();
            float scale = scaleRange[0] + (float) Math.random() * (scaleRange[1] - scaleRange[0]);
            float yaw = (float) (Math.random() * Math.PI * 2.0);
            double offsetX = (Math.random() - 0.5) * 0.8;
            double offsetZ = (Math.random() - 0.5) * 0.8;

            @Nullable String columnFluidAssetId =
                column.fluid().isRegistered() ? column.fluid().fluidAssetId() : null;

            Ref<EntityStore> shadowRef =
                FishShadowEntityPool.spawnShadow(
                    store,
                    spawnSpecies,
                    bodyType,
                    columnFluidAssetId,
                    new Vector3d(blockX + 0.5 + offsetX, column.spawnY(), blockZ + 0.5 + offsetZ),
                    yaw,
                    scale
                );
            if (shadowRef != null) {
                results.add(new SpawnResult(spawnSpecies));
            }
        }

        return new SpawnBatchResult(requested, results.size(), List.copyOf(results));
    }

    public record SpawnResult(@Nonnull FishSpeciesAsset species) {}

    public record SpawnBatchResult(int requested, int spawned, @Nonnull List<SpawnResult> results) {}

    @Nullable
    private static WaterColumn findWaterColumnForSpawnAttempt(
        @Nonnull World world,
        @Nonnull Vector3d origin,
        int searchRadius,
        int attemptIndex
    ) {
        if (attemptIndex == 0) {
            return findNearestWaterColumn(world, origin, searchRadius);
        }

        int centerX = (int) Math.floor(origin.x);
        int centerZ = (int) Math.floor(origin.z);
        for (int tries = 0; tries < 12; tries++) {
            int dx = (int) (Math.random() * (searchRadius * 2 + 1)) - searchRadius;
            int dz = (int) (Math.random() * (searchRadius * 2 + 1)) - searchRadius;
            WaterColumn column = findWaterColumnAt(world, centerX + dx, centerZ + dz, 1, origin.y);
            if (column != null) {
                return column;
            }
        }
        return findNearestWaterColumn(world, origin, searchRadius);
    }

    @Nullable
    private static WaterColumn findNearestWaterColumn(@Nonnull World world, @Nonnull Vector3d origin, int searchRadius) {
        int centerX = (int) Math.floor(origin.x);
        int centerZ = (int) Math.floor(origin.z);
        WaterColumn best = null;
        double bestDistSq = Double.MAX_VALUE;

        for (int dx = -searchRadius; dx <= searchRadius; dx++) {
            for (int dz = -searchRadius; dz <= searchRadius; dz++) {
                int x = centerX + dx;
                int z = centerZ + dz;
                WaterColumn column = findWaterColumnAt(world, x, z, 1, origin.y);
                if (column == null) {
                    continue;
                }
                double distSq = dx * (double) dx + dz * (double) dz;
                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    best = column;
                }
            }
        }
        return best;
    }

    @Nullable
    static WaterColumn findWaterColumnAt(@Nonnull World world, int x, int z, int minDepth) {
        return findWaterColumnAt(world, x, z, minDepth, Double.POSITIVE_INFINITY, null);
    }

    @Nullable
    static WaterColumn findWaterColumnAt(
        @Nonnull World world,
        int x,
        int z,
        int minDepth,
        double referenceWorldY
    ) {
        return findWaterColumnAt(world, x, z, minDepth, referenceWorldY, null);
    }

    @Nullable
    static WaterColumn findWaterColumnAt(
        @Nonnull World world,
        int x,
        int z,
        int minDepth,
        double referenceWorldY,
        @Nullable FishFluidHelper.ColumnFluid fluidFilter
    ) {
        return selectBestColumn(findAllFluidColumnsAt(world, x, z, minDepth, fluidFilter), referenceWorldY);
    }

    @Nonnull
    static List<WaterColumn> findAllFluidColumnsAt(
        @Nonnull World world,
        int x,
        int z,
        int minDepth,
        @Nullable FishFluidHelper.ColumnFluid fluidFilter
    ) {
        List<WaterColumn> columns = new ArrayList<>();
        for (int y = 320; y >= 0; ) {
            FishFluidHelper.ColumnFluid fluid = FishFluidHelper.fluidTypeAt(world, x, y, z);
            if (fluid == null || (fluidFilter != null && !fluid.matchesFilter(fluidFilter))) {
                y--;
                continue;
            }

            int surfaceY = y;
            int bottomY = y;
            while (bottomY > 0) {
                FishFluidHelper.ColumnFluid below = FishFluidHelper.fluidTypeAt(world, x, bottomY - 1, z);
                if (below == null || !fluid.sameAs(below)) {
                    break;
                }
                bottomY--;
            }

            int depth = surfaceY - bottomY + 1;
            if (depth >= minDepth) {
                columns.add(
                    new WaterColumn(x, z, surfaceY, (float) waterSurfaceWorldY(surfaceY), depth, fluid)
                );
            }

            y = bottomY - 1;
        }
        return columns;
    }

    @Nullable
    private static WaterColumn selectBestColumn(@Nonnull List<WaterColumn> columns, double referenceWorldY) {
        if (columns.isEmpty()) {
            return null;
        }
        WaterColumn best = columns.get(0);
        double bestScore = Double.MAX_VALUE;
        int refBlockY = (int) Math.floor(referenceWorldY);
        for (WaterColumn column : columns) {
            int bottomY = column.surfaceY() - column.depth() + 1;
            double score = scoreWaterColumn(column.surfaceY(), bottomY, refBlockY, referenceWorldY);
            if (score < bestScore) {
                bestScore = score;
                best = column;
            }
        }
        return best;
    }

    private static double scoreWaterColumn(int surfaceY, int bottomY, int refBlockY, double referenceWorldY) {
        if (refBlockY >= bottomY && refBlockY <= surfaceY) {
            return -1.0;
        }
        return Math.abs(waterSurfaceWorldY(surfaceY) - referenceWorldY);
    }

    /** Solid block at or below {@code startBlockY} in the column, ignoring fluids. */
    public static int findSolidFloorBlockYBelow(@Nonnull World world, int x, int z, int startBlockY) {
        int scanY = Math.min(Math.max(startBlockY, 0), 320);
        for (int y = scanY; y >= 0; y--) {
            if (isSolidAt(world, x, y, z)) {
                return y;
            }
        }
        return -1;
    }

    static boolean isUnderground(@Nonnull World world, int x, int z, int waterSurfaceBlockY, int coverScanDepth) {
        return isUnderground(world, x, z, waterSurfaceBlockY, coverScanDepth, -1);
    }

    static boolean isUnderground(
        @Nonnull World world,
        int x,
        int z,
        int waterSurfaceBlockY,
        int coverScanDepth,
        int environmentIndex
    ) {
        if (hasSolidCoverAbove(world, x, z, waterSurfaceBlockY)) {
            return true;
        }
        return environmentIndex >= 0 && isCaveEnvironment(environmentIndex);
    }

    /** True when any solid block exists above the water surface in this column (cavern ceiling, etc.). */
    private static boolean hasSolidCoverAbove(
        @Nonnull World world,
        int x,
        int z,
        int waterSurfaceBlockY
    ) {
        for (int y = waterSurfaceBlockY + 1; y <= 320; y++) {
            if (isSolidAt(world, x, y, z)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isCaveEnvironment(int environmentIndex) {
        Environment environment = Environment.getAssetMap().getAsset(environmentIndex);
        return environment != null
            && environment.getId() != null
            && environment.getId().contains("_Caves");
    }

    private static int resolveEnvironmentIndex(@Nonnull World world, int blockX, int blockY, int blockZ) {
        return ChunkSectionBlockUtil.environmentAt(world, blockX, blockY, blockZ, 0);
    }

    public static boolean matchesSpawnEnvironment(
        @Nonnull FishSpeciesAsset species,
        int environmentIndex,
        @Nonnull World world,
        int x,
        int z
    ) {
        return matchesSpawnEnvironment(species, environmentIndex, world, x, z, EnvironmentMatchMode.STRICT);
    }

    public static boolean matchesSpawnEnvironment(
        @Nonnull FishSpeciesAsset species,
        int environmentIndex,
        @Nonnull World world,
        int x,
        int z,
        int playerEnvironmentIndex
    ) {
        return matchesSpawnEnvironment(species, environmentIndex, world, x, z, EnvironmentMatchMode.STRICT);
    }

    public static boolean matchesSpawnEnvironment(
        @Nonnull FishSpeciesAsset species,
        int environmentIndex,
        @Nonnull World world,
        int x,
        int z,
        @Nonnull EnvironmentMatchMode mode
    ) {
        return matchesSpawnEnvironment(species, environmentIndex, world, x, z, mode, null);
    }

    public static boolean matchesSpawnEnvironment(
        @Nonnull FishSpeciesAsset species,
        int environmentIndex,
        @Nonnull World world,
        int x,
        int z,
        @Nonnull EnvironmentMatchMode mode,
        @Nullable FishingSpawnRegionContext regionContext
    ) {
        String worldZone = getWorldZonePrefix(world, x, z);
        if (regionContext != null) {
            if (regionContext.getEffectiveZonePrefix() != null) {
                worldZone = regionContext.getEffectiveZonePrefix();
            }
            if (!regionContext.isIgnoreWorldZoneGate() && worldZone != null && !speciesSupportsWorldZone(species, worldZone)) {
                return false;
            }
        } else if (worldZone != null && !speciesSupportsWorldZone(species, worldZone)) {
            return false;
        }

        String speciesZone = getSpeciesZonePrefix(species);
        if (speciesZone != null && worldZone != null && !zonesMatch(speciesZone, worldZone)) {
            return false;
        }
        if (mode == EnvironmentMatchMode.ZONE_ONLY) {
            return speciesZone != null && worldZone != null && zonesMatch(speciesZone, worldZone);
        }

        if (regionContext != null && regionContext.getRegionEnvironmentIndices().length > 0) {
            int[] regionIndices = regionContext.getRegionEnvironmentIndices();
            int[] speciesIndices = species.getAllowedEnvironmentIndices();
            if (speciesIndices.length > 0) {
                for (int speciesIndex : speciesIndices) {
                    for (int regionIndex : regionIndices) {
                        if (speciesIndex == regionIndex) {
                            return true;
                        }
                    }
                }
            }
        }

        int[] allowed = species.getAllowedEnvironmentIndices();
        if (allowed.length > 0) {
            for (int index : allowed) {
                if (index != environmentIndex) {
                    continue;
                }
                String envZone = FishSpeciesRegistry.getEnvironmentZonePrefix(index);
                if (envZone == null || worldZone == null || zonesMatch(envZone, worldZone)) {
                    return true;
                }
            }
        }

        String biomeName = regionContext != null && regionContext.getEffectiveBiome() != null
            ? regionContext.getEffectiveBiome()
            : WaterBodyClassifier.getBiomeName(world, x, z);
        if (biomeName == null) {
            return allowed.length == 0 && !species.getSpawnLocation().hasEnvironments() && !species.getSpawnLocation().hasBiomes();
        }

        FishSpawnLocation location = species.getSpawnLocation();
        if (location.hasBiomes()) {
            for (String biomeId : location.getBiomes()) {
                if (biomeName.equalsIgnoreCase(biomeId) || biomeName.toLowerCase().contains(biomeId.toLowerCase())) {
                    return true;
                }
            }
        }
        if (location.hasEnvironments()) {
            for (String envId : location.getEnvironments()) {
                if (biomeMatchesEnvironmentId(biomeName, envId, worldZone)) {
                    return true;
                }
            }
        }
        if (location.hasZone()) {
            return biomeMatchesZone(biomeName, location.getZone());
        }
        return allowed.length == 0;
    }

    public static boolean matchesUndergroundFilter(
        @Nonnull World world,
        int x,
        int z,
        int surfaceY,
        @Nonnull FishSpeciesAsset species,
        @Nullable FishingSpawnRegionContext regionContext
    ) {
        FishingModConfig config = FishingModConfig.get();
        int environmentIndex = resolveEnvironmentIndex(world, x, surfaceY, z);
        boolean underground =
            isUnderground(world, x, z, surfaceY, config.getUndergroundSurfaceOffset(), environmentIndex);

        String zonePrefix = regionContext != null && regionContext.getEffectiveZonePrefix() != null
            ? regionContext.getEffectiveZonePrefix()
            : getWorldZonePrefix(world, x, z);
        if (zonePrefix != null && zonePrefix.equalsIgnoreCase("Zone4") && !underground) {
            return false;
        }
        if (FishSpeciesRegistry.requiresUndergroundSpawn(species)) {
            return underground;
        }
        if (species.isUndergroundOnly()) {
            return underground;
        }
        return !underground;
    }

    public static boolean matchesUndergroundFilter(
        @Nonnull World world,
        int x,
        int z,
        int surfaceY,
        @Nonnull FishSpeciesAsset species
    ) {
        return matchesUndergroundFilter(world, x, z, surfaceY, species, null);
    }

    /** World time and weather at a spawn column's environment index. */
    public record SpawnConditions(@Nonnull WorldTimeResource worldTime, int weatherIndex) {}

    @Nonnull
    public static SpawnConditions resolveSpawnConditions(@Nonnull World world, int environmentIndex) {
        var store = world.getEntityStore().getStore();
        WorldTimeResource worldTime = store.getResource(WorldTimeResource.getResourceType());
        WeatherResource weatherResource = store.getResource(WeatherResource.getResourceType());
        int weatherIndex =
            weatherResource != null
                ? weatherResource.getWeatherIndexForEnvironment(environmentIndex)
                : AssetMapWithIndexes.NOT_FOUND;
        return new SpawnConditions(worldTime, weatherIndex);
    }

    public static boolean matchesDayTimeRange(@Nonnull FishSpeciesAsset species, @Nonnull WorldTimeResource worldTime) {
        float[] range = species.getDayTimeRange();
        return matchesDayTimeRange(range, worldTime);
    }

    public static boolean matchesDayTimeRange(@Nullable float[] range, @Nonnull WorldTimeResource worldTime) {
        if (range == null || range.length < 2) {
            return true;
        }
        // Match vanilla HourRangeTriggerCondition: species JSON hours are clock hours (getCurrentHour),
        // not scaled day/night timeline hours (isScaledDayTimeWithinRange).
        int minHour = normalizeHour(range[0]);
        int maxHour = normalizeHour(range[1]);
        int currentHour = worldTime.getCurrentHour();
        if (minHour > maxHour) {
            return currentHour >= minHour || currentHour < maxHour;
        }
        return currentHour >= minHour && currentHour < maxHour;
    }

    private static int normalizeHour(float hour) {
        int normalized = ((int) Math.floor(hour)) % WorldTimeResource.HOURS_PER_DAY;
        return normalized < 0 ? normalized + WorldTimeResource.HOURS_PER_DAY : normalized;
    }

    public static boolean matchesWeather(@Nonnull FishSpeciesAsset species, int currentWeatherIndex) {
        return matchesWeather(species.getWeatherIndexes(), currentWeatherIndex);
    }

    public static boolean matchesWeather(@Nonnull int[] allowed, int currentWeatherIndex) {
        if (allowed.length == 0) {
            return true;
        }
        if (currentWeatherIndex == AssetMapWithIndexes.NOT_FOUND) {
            return false;
        }
        return Arrays.binarySearch(allowed, currentWeatherIndex) >= 0;
    }

    public static boolean matchesSpawnConditions(
        @Nonnull FishSpeciesAsset species,
        @Nonnull SpawnConditions conditions
    ) {
        return matchesDayTimeRange(species, conditions.worldTime())
            && matchesWeather(species, conditions.weatherIndex());
    }

    @Nullable
    public static String getWorldZoneName(@Nonnull World world, int blockX, int blockZ) {
        IWorldGen worldGen = world.getChunkStore().getGenerator();
        if (!(worldGen instanceof ChunkGenerator generator)) {
            return null;
        }
        int seed = (int) world.getWorldConfig().getSeed();
        return generator.getZoneBiomeResultAt(seed, blockX, blockZ).getZoneResult().getZone().name();
    }

    public static boolean isZone4(@Nonnull World world, int blockX, int blockZ) {
        String zone = getWorldZonePrefix(world, blockX, blockZ);
        return zone != null && zone.equalsIgnoreCase("Zone4");
    }

    @Nullable
    public static String getWorldZonePrefix(@Nonnull World world, int blockX, int blockZ) {
        return extractZonePrefix(getWorldZoneName(world, blockX, blockZ));
    }

    @Nullable
    public static String getSpeciesZonePrefix(@Nonnull FishSpeciesAsset species) {
        FishSpawnLocation location = species.getSpawnLocation();
        if (location.hasZone()) {
            return extractZonePrefix(location.getZone());
        }
        return FishSpeciesRegistry.getPrimaryZonePrefix(species);
    }

    @Nullable
    public static String extractZonePrefix(@Nullable String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        Matcher matcher = ZONE_PREFIX_PATTERN.matcher(id);
        if (matcher.find()) {
            return "Zone" + matcher.group(1);
        }
        return null;
    }

    public static boolean zonesMatch(@Nonnull String left, @Nonnull String right) {
        return left.equalsIgnoreCase(right);
    }

    /** True when the species lists at least one environment (or Zone field) for this world zone. */
    public static boolean speciesSupportsWorldZone(@Nonnull FishSpeciesAsset species, @Nonnull String worldZone) {
        FishSpawnLocation location = species.getSpawnLocation();
        if (location.hasZone()) {
            String required = extractZonePrefix(location.getZone());
            return required == null || zonesMatch(required, worldZone);
        }
        if (!location.hasEnvironments()) {
            return true;
        }
        boolean foundEnvZone = false;
        for (String envId : location.getEnvironments()) {
            String envZone = extractZonePrefix(envId);
            if (envZone == null) {
                continue;
            }
            foundEnvZone = true;
            if (zonesMatch(envZone, worldZone)) {
                return true;
            }
        }
        return !foundEnvZone;
    }

    public static boolean hasWaterAt(@Nonnull World world, int blockX, int blockZ) {
        return findSurfaceWaterBlockY(world, blockX, blockZ) >= 0;
    }

    /** Moves the shadow on the XZ plane only if the destination block column contains water. */
    public static boolean tryMoveOnWaterSurface(
        @Nullable World world,
        @Nonnull Vector3d position,
        double deltaX,
        double deltaZ
    ) {
        return tryMoveOnFluidSurface(world, position, deltaX, deltaZ, WaterBodyType.Pond);
    }

    public static boolean tryMoveOnFluidSurface(
        @Nullable World world,
        @Nonnull Vector3d position,
        double deltaX,
        double deltaZ,
        @Nonnull WaterBodyType bodyType
    ) {
        return tryMoveOnFluidSurface(world, position, deltaX, deltaZ, FishFluidHelper.columnFluidFor(bodyType));
    }

    public static boolean tryMoveOnFluidSurface(
        @Nullable World world,
        @Nonnull Vector3d position,
        double deltaX,
        double deltaZ,
        @Nonnull FishFluidHelper.ColumnFluid fluid
    ) {
        if (world == null) {
            return false;
        }
        double nextX = position.x + deltaX;
        double nextZ = position.z + deltaZ;
        int blockX = (int) Math.floor(nextX);
        int blockZ = (int) Math.floor(nextZ);
        int surfaceY = findSurfaceFluidBlockYNear(world, blockX, blockZ, position.y, fluid);
        if (surfaceY < 0) {
            return false;
        }
        position.x = nextX;
        position.z = nextZ;
        position.y = waterSurfaceWorldY(surfaceY);
        return true;
    }

    @Nullable
    public static Vector3d clampPositionToWater(@Nullable World world, @Nonnull Vector3d position) {
        if (world == null) {
            return null;
        }
        int blockX = (int) Math.floor(position.x);
        int blockZ = (int) Math.floor(position.z);
        int surfaceY =
            findSurfaceFluidBlockYNear(world, blockX, blockZ, position.y, FishFluidHelper.ColumnFluid.WATER);
        if (surfaceY < 0) {
            return null;
        }
        return new Vector3d(blockX + 0.5, waterSurfaceWorldY(surfaceY), blockZ + 0.5);
    }

    @Nullable
    static WaterColumn findNearestWaterColumnInRadius(
        @Nonnull World world,
        @Nonnull Vector3d origin,
        int searchRadius,
        int minDepth
    ) {
        int centerX = (int) Math.floor(origin.x);
        int centerZ = (int) Math.floor(origin.z);
        WaterColumn best = null;
        double bestDistSq = Double.MAX_VALUE;

        for (int dx = -searchRadius; dx <= searchRadius; dx++) {
            for (int dz = -searchRadius; dz <= searchRadius; dz++) {
                int x = centerX + dx;
                int z = centerZ + dz;
                WaterColumn column = findWaterColumnAt(world, x, z, minDepth, origin.y);
                if (column == null) {
                    continue;
                }
                double distSq = dx * (double) dx + dz * (double) dz;
                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    best = column;
                }
            }
        }
        return best;
    }

    private static boolean biomeMatchesEnvironmentId(
        @Nonnull String biomeName,
        @Nonnull String envId,
        @Nullable String worldZone
    ) {
        String envZone = extractZonePrefix(envId);
        if (envZone != null && worldZone != null && !zonesMatch(envZone, worldZone)) {
            return false;
        }

        String biome = biomeName.toLowerCase();
        String env = envId.toLowerCase();
        if (env.startsWith("env_")) {
            env = env.substring(4);
        }
        int underscore = env.indexOf('_');
        if (underscore >= 0 && underscore < env.length() - 1) {
            String habitat = env.substring(underscore + 1);
            if (biome.contains(habitat)) {
                return true;
            }
        }
        return biome.contains(env);
    }

    private static boolean biomeMatchesZone(@Nonnull String biomeName, @Nonnull String zone) {
        String biome = biomeName.toLowerCase();
        String zoneLower = zone.toLowerCase();
        return biome.contains(zoneLower);
    }

    private static boolean isSolidAt(@Nonnull World world, int x, int y, int z) {
        if (FishFluidHelper.isFishableFluidAt(world, x, y, z)) {
            return false;
        }
        if (ChunkSectionBlockUtil.worldChunkIfTicking(world, x, z) == null) {
            return false;
        }
        return ChunkSectionBlockUtil.blockId(world, x, y, z) != BlockType.EMPTY_ID;
    }

    private static boolean isWaterAt(@Nonnull World world, int x, int y, int z) {
        return FishFluidHelper.isWaterFluidAt(world, x, y, z);
    }

    /** Thread-safe water check for use from parallel entity iteration or the world thread. */
    public static boolean isInWater(@Nonnull World world, @Nonnull Vector3d pos) {
        return isWaterAt(world, (int) Math.floor(pos.x), (int) Math.floor(pos.y), (int) Math.floor(pos.z));
    }

    public record WaterColumn(
        int blockX,
        int blockZ,
        int surfaceY,
        float spawnY,
        int depth,
        @Nonnull FishFluidHelper.ColumnFluid fluid
    ) {}

    public record WaterScanResult(int shallowColumns, int validColumns) {}

    @Nonnull
    public static WaterScanResult scanWaterColumnsInRadius(
        @Nonnull World world,
        @Nonnull Vector3d origin,
        int searchRadius,
        int minDepth
    ) {
        int centerX = (int) Math.floor(origin.x);
        int centerZ = (int) Math.floor(origin.z);
        int shallow = 0;
        int valid = 0;

        for (int dx = -searchRadius; dx <= searchRadius; dx++) {
            for (int dz = -searchRadius; dz <= searchRadius; dz++) {
                if (dx * (double) dx + dz * (double) dz > searchRadius * searchRadius) {
                    continue;
                }
                int x = centerX + dx;
                int z = centerZ + dz;
                if (findWaterColumnAt(world, x, z, 1, origin.y, null) != null) {
                    shallow++;
                }
                if (findWaterColumnAt(world, x, z, minDepth, origin.y, null) != null) {
                    valid++;
                }
            }
        }
        return new WaterScanResult(shallow, valid);
    }
}
