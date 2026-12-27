package dev.mutantsdance;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Walking, crawling through 1-block gaps and climbing walls are all part of one route. */
public class CrawlNodeEvaluator extends WalkNodeEvaluator {
    /** Higher walls are not planned as a route, the mutant just climbs them when it gets there. */
    private static final int MAX_LEDGE = 24;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    @Override
    public void prepare(PathNavigationRegion region, Mob mob) {
        super.prepare(region, mob);
        entityHeight = 1;
    }

    @Override
    public int getNeighbors(Node[] out, Node node) {
        int count = super.getNeighbors(out, node);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            int x = node.x + side.getStepX();
            int z = node.z + side.getStepZ();
            // there has to be a wall to climb, starting at the feet
            if (passable(x, node.y, z)) continue;
            if (!passable(node.x, node.y + 1, node.z)) continue;
            for (int height = 2; height <= MAX_LEDGE && count < out.length; height++) {
                // nothing may hang over the climber: an overhang blocks the way up
                if (!passable(node.x, node.y + height, node.z)) break;
                if (passable(x, node.y + height, z) && !passable(x, node.y + height - 1, z)) {
                    Node ledge = getNode(x, node.y + height, z);
                    if (!ledge.closed) {
                        ledge.type = BlockPathTypes.WALKABLE;
                        ledge.costMalus = Math.max(ledge.costMalus, height * 0.5F);
                        out[count++] = ledge;
                    }
                    break;
                }
            }
        }
        return count;
    }

    /** Air, carpets and bottom slabs can be entered; full blocks and lava cannot. */
    private boolean passable(int x, int y, int z) {
        cursor.set(x, y, z);
        BlockState state = level.getBlockState(cursor);
        if (state.getFluidState().is(FluidTags.LAVA)) return false;
        VoxelShape shape = state.getCollisionShape(level, cursor);
        return shape.isEmpty() || shape.max(Direction.Axis.Y) <= 0.5D;
    }
}
