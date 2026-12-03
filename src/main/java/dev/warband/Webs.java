package dev.warband;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayDeque;

/** Removes cobwebs placed by bots so fights do not leave the map covered. */
public class Webs {
    private record Web(ServerLevel level, BlockPos pos, int removeAt) {
    }

    private final ArrayDeque<Web> webs = new ArrayDeque<>();

    public void track(ServerLevel level, BlockPos pos) {
        webs.add(new Web(level, pos, level.getServer().getTickCount() + Warband.config().cobwebLifetimeTicks));
    }

    public void tick(int now) {
        while (!webs.isEmpty() && webs.peek().removeAt <= now) remove(webs.poll());
    }

    public void removeAll() {
        while (!webs.isEmpty()) remove(webs.poll());
    }

    private void remove(Web w) {
        if (w.level.getBlockState(w.pos).is(Blocks.COBWEB)) w.level.removeBlock(w.pos, false);
    }
}
