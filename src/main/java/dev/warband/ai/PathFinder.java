package dev.warband.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Small A* used only when a bot is stuck. All bots share one node budget per tick,
 * so path searches can never take over the server tick.
 */
public final class PathFinder {
    private static final int MAX_PER_SEARCH = 300;
    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static int budget;

    private PathFinder() {
    }

    public static void resetBudget(int nodes) {
        budget = nodes;
    }

    private static final class Node implements Comparable<Node> {
        final BlockPos pos;
        final Node parent;
        final double cost;
        final double score;

        Node(BlockPos pos, Node parent, double cost, BlockPos goal) {
            this.pos = pos;
            this.parent = parent;
            this.cost = cost;
            this.score = cost + Math.sqrt(pos.distSqr(goal));
        }

        @Override
        public int compareTo(Node o) {
            return Double.compare(score, o.score);
        }
    }

    private static boolean passable(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (s.getFluidState().is(FluidTags.LAVA) || s.is(Blocks.FIRE) || s.is(Blocks.COBWEB)) return false;
        return s.getCollisionShape(level, pos).isEmpty();
    }

    static boolean standable(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos) || !passable(level, pos) || !passable(level, pos.above())) return false;
        BlockPos below = pos.below();
        BlockState floor = level.getBlockState(below);
        if (floor.getFluidState().is(FluidTags.WATER) || level.getBlockState(pos).getFluidState().is(FluidTags.WATER)) return true;
        if (floor.is(Blocks.MAGMA_BLOCK) || floor.is(Blocks.CACTUS)) return false;
        VoxelShape shape = floor.getCollisionShape(level, below);
        return !shape.isEmpty() && shape.max(Direction.Axis.Y) <= 1.0;
    }

    /** Returns waypoints towards goal (possibly partial), or an empty list if nothing is available. */
    static List<BlockPos> find(ServerLevel level, BlockPos start, BlockPos goal) {
        if (budget <= 0) return Collections.emptyList();
        PriorityQueue<Node> open = new PriorityQueue<>();
        Map<BlockPos, Double> seen = new HashMap<>();
        Node first = new Node(start, null, 0, goal);
        Node best = first;
        open.add(first);
        seen.put(start, 0.0);
        int used = 0;
        while (!open.isEmpty() && used < MAX_PER_SEARCH && budget > 0) {
            Node n = open.poll();
            used++;
            budget--;
            if (n.pos.distSqr(goal) < best.pos.distSqr(goal)) best = n;
            if (n.pos.distSqr(goal) <= 2) break;
            for (int[] d : DIRS) {
                BlockPos flat = n.pos.offset(d[0], 0, d[1]);
                BlockPos next = null;
                if (standable(level, flat)) {
                    next = flat;
                } else if (standable(level, flat.above()) && passable(level, n.pos.above(2))) {
                    next = flat.above();
                } else if (passable(level, flat) && passable(level, flat.above())) {
                    for (int drop = 1; drop <= 3; drop++) {
                        if (standable(level, flat.below(drop))) {
                            next = flat.below(drop);
                            break;
                        }
                        if (!passable(level, flat.below(drop))) break;
                    }
                }
                if (next == null) continue;
                double cost = n.cost + 1 + Math.abs(next.getY() - n.pos.getY()) * 0.5;
                Double old = seen.get(next);
                if (old != null && old <= cost) continue;
                seen.put(next, cost);
                open.add(new Node(next, n, cost, goal));
            }
        }
        List<BlockPos> path = new ArrayList<>();
        for (Node n = best; n != null && n.parent != null; n = n.parent) path.add(n.pos);
        Collections.reverse(path);
        return path;
    }
}
