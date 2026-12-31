package com.tetogotchi.entity;

import net.minecraft.block.Blocks;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.StructureTags;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureSet;
import net.minecraft.structure.StructureSetKeys;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.Util;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.BiomeCoords;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.gen.chunk.placement.RandomSpreadStructurePlacement;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** One search, advanced on the server thread once per tick. */
final class TetoDestinations {
    record Result(BlockPos pos, String key) {}

    private static final String VILLAGE = "destination.tetogotchi.village";
    private static final Map<RegistryKey<Biome>, String> BIOMES = Map.of(
            BiomeKeys.CHERRY_GROVE, "biome.minecraft.cherry_grove",
            BiomeKeys.FLOWER_FOREST, "biome.minecraft.flower_forest",
            BiomeKeys.MEADOW, "biome.minecraft.meadow",
            BiomeKeys.SUNFLOWER_PLAINS, "biome.minecraft.sunflower_plains");
    private static final int CELLS_PER_TICK = 16, MAX_CHECKS = 2, MAX_WAIT = 200;
    private static final int MIN_DISTANCE = 128, MAX_DISTANCE = 2048;
    private static final int STRIDE = 6; // chunks per cell, with a random sample inside each cell
    private final BlockPos origin;
    private final Random random;
    private final Map<String, ChunkPos> candidates = new LinkedHashMap<>();
    private Iterator<BlockPos.Mutable> cells;
    private StructureSet villages;
    private boolean searchBiomes, done;
    private ChunkPos pending;
    private int checks, waiting;

    TetoDestinations(BlockPos origin, Random rng) {
        this.origin = origin.toImmutable();
        this.random = rng.split();
    }

    boolean exhausted() {
        return done;
    }

    static boolean valid(String key) {
        return key != null && (VILLAGE.equals(key) || BIOMES.containsValue(key));
    }

    private static String biomeKey(RegistryEntry<Biome> biome) {
        return biome.getKey().map(BIOMES::get).orElse(null);
    }

    Result step(ServerWorld world) {
        if (done) return null;
        if (world.getRegistryKey() != World.OVERWORLD || !world.isInBuildLimit(origin)) {
            done = true;
            return null;
        }
        if (cells == null) begin(world);
        if (pending == null) {
            for (int i = 0; i < CELLS_PER_TICK && cells.hasNext() && candidates.size() < 3; i++) {
                probe(world, cells.next());
            }
            if (cells.hasNext() && candidates.size() < 3) return null;
            if (candidates.isEmpty()) {
                done = true;
                return null;
            }
            // Give each kind of destination a chance, regardless of its area on the map.
            pending = Util.getRandom(new ArrayList<>(candidates.values()), random);
            candidates.values().removeIf(pending::equals);
            checks++;
            waiting = 0;
        }

        var manager = world.getChunkManager();
        WorldChunk chunk = manager.getWorldChunk(pending.x, pending.z);
        if (chunk == null) {
            // Radius zero, loading only. The vanilla ticket expires even if the trip is cancelled.
            if (waiting++ == 0) manager.addTicket(ChunkTicketType.PLAYER_SPAWN, pending, 0);
            if (waiting < MAX_WAIT) return null;
        }
        Result result = chunk == null ? null : inspect(world, chunk);
        pending = null;
        done = result != null || checks >= MAX_CHECKS || candidates.isEmpty();
        return result;
    }

    private void begin(ServerWorld world) {
        var manager = world.getChunkManager();
        searchBiomes = manager.getChunkGenerator().getBiomeSource().getBiomes().stream().anyMatch(b -> biomeKey(b) != null);
        if (world.getServer().getSaveProperties().getGeneratorOptions().shouldGenerateStructures()) {
            for (var entry : manager.getStructurePlacementCalculator().getStructureSets()) {
                if (entry.matchesKey(StructureSetKeys.VILLAGES) && entry.value().placement() instanceof RandomSpreadStructurePlacement) {
                    villages = entry.value();
                    break;
                }
            }
        }
        Direction first = Direction.Type.HORIZONTAL.random(random);
        int radius = searchBiomes ? 21 : villages != null ? 3 : 0;
        cells = BlockPos.iterateInSquare(BlockPos.ORIGIN, radius, first, first.rotateYClockwise()).iterator();
    }

    private void probe(ServerWorld world, BlockPos cell) {
        int cx = origin.getX() >> 4, cz = origin.getZ() >> 4;
        if (searchBiomes) {
            ChunkPos pos = new ChunkPos(cx + cell.getX() * STRIDE + random.nextInt(STRIDE) - STRIDE / 2,
                    cz + cell.getZ() * STRIDE + random.nextInt(STRIDE) - STRIDE / 2);
            if (inRange(world, pos)) {
                String key = biomeKey(sample(world, pos.getCenterX(), pos.getCenterZ()));
                if (key != null) candidates.putIfAbsent(key, pos);
            }
        }
        if (villages == null || candidates.containsKey(VILLAGE) || Math.abs(cell.getX()) > 3 || Math.abs(cell.getZ()) > 3) return;
        var placement = (RandomSpreadStructurePlacement) villages.placement();
        long seed = world.getChunkManager().getStructurePlacementCalculator().getStructureSeed();
        ChunkPos start = placement.getStartChunk(seed, cx + cell.getX() * placement.getSpacing(), cz + cell.getZ() * placement.getSpacing());
        if (!inRange(world, start)) return;
        var biome = sample(world, start.getStartX(), start.getStartZ());
        for (var entry : villages.structures()) {
            if (entry.structure().value().getValidBiomes().contains(biome)) {
                candidates.put(VILLAGE, start);
                break;
            }
        }
    }

    private boolean inRange(ServerWorld world, ChunkPos pos) {
        // Leave room for the five-block spiral on both axes when checking the final column.
        double distance = origin.getSquaredDistance(pos.getCenterX(), origin.getY(), pos.getCenterZ());
        return distance >= (MIN_DISTANCE + 8) * (MIN_DISTANCE + 8) && distance <= (MAX_DISTANCE - 8) * (MAX_DISTANCE - 8)
                && pos.isLoadable() && world.getWorldBorder().contains(pos);
    }

    // Quart coordinates, no chunk requests. A sample is only a hint, never a destination.
    private static RegistryEntry<Biome> sample(ServerWorld world, int x, int z) {
        return world.getGeneratorStoredBiome(BiomeCoords.fromBlock(x), BiomeCoords.fromBlock(world.getSeaLevel() + 48), BiomeCoords.fromBlock(z));
    }

    private static StructureStart village(ServerWorld world, WorldChunk chunk) {
        var registry = world.getRegistryManager().getOrThrow(RegistryKeys.STRUCTURE);
        for (var start : chunk.getStructureStarts().values()) {
            if (start.hasChildren() && registry.getEntry(start.getStructure()).isIn(StructureTags.VILLAGE)) return start;
        }
        return null;
    }

    private Result inspect(ServerWorld world, WorldChunk chunk) {
        var village = village(world, chunk);
        var biomes = world.getBiomeAccess().withSource(chunk::getBiomeForNoiseGen);
        // An interior column keeps all eight possible biome samples inside this chunk.
        BlockPos center = chunk.getPos().getCenterAtY(0);
        for (var column : BlockPos.iterateInSquare(center, 5, Direction.EAST, Direction.SOUTH)) {
            int x = column.getX(), z = column.getZ();
            BlockPos pos = new BlockPos(x, chunk.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) + 1, z);
            if (!world.isInBuildLimit(pos.up()) || !world.isInBuildLimit(pos.down()) || !world.getWorldBorder().contains(pos)) continue;
            var floor = chunk.getBlockState(pos.down());
            if (!(floor.isIn(BlockTags.DIRT) || floor.isOf(Blocks.SAND) || floor.isOf(Blocks.SNOW_BLOCK))
                    || !floor.getFluidState().isEmpty() || !floor.isSolidBlock(chunk, pos.down())
                    || !chunk.getBlockState(pos).isAir() || !chunk.getBlockState(pos.up()).isAir()) continue;
            if (village != null && village.getBoundingBox().contains(pos)) return new Result(pos, VILLAGE);
            String key = biomeKey(biomes.getBiome(pos));
            if (key != null) return new Result(pos, key);
        }
        return null;
    }

    static boolean arrived(ServerWorld world, Result result, BlockPos feet) {
        if (world.getRegistryKey() != World.OVERWORLD || result == null || result.pos() == null || feet == null || !valid(result.key())) return false;
        BlockPos pos = result.pos();
        if (!world.isInBuildLimit(pos) || !world.isInBuildLimit(feet) || !world.getWorldBorder().contains(pos)
                || !world.getWorldBorder().contains(feet) || pos.getSquaredDistance(feet.getX(), pos.getY(), feet.getZ()) > 16 * 16
                || Math.abs(pos.getY() - feet.getY()) > 8) return false;
        var manager = world.getChunkManager();
        var target = manager.getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4);
        var here = manager.getWorldChunk(feet.getX() >> 4, feet.getZ() >> 4);
        if (target == null || here == null) return false;
        if (VILLAGE.equals(result.key())) {
            var village = village(world, target);
            return village != null && village.getBoundingBox().contains(pos) && village.getBoundingBox().contains(feet);
        }
        return matches(world, pos, result.key()) && (pos.equals(feet) || matches(world, feet, result.key()));
    }

    private static boolean matches(ServerWorld world, BlockPos pos, String key) {
        // At a chunk edge BiomeAccess may select a neighbouring quart. Never wait for that chunk.
        for (int x = (pos.getX() - 2) >> 4; x <= (pos.getX() + 2) >> 4; x++) {
            for (int z = (pos.getZ() - 2) >> 4; z <= (pos.getZ() + 2) >> 4; z++) {
                if (world.getChunkManager().getWorldChunk(x, z) == null) return false;
            }
        }
        return key.equals(biomeKey(world.getBiome(pos)));
    }
}
