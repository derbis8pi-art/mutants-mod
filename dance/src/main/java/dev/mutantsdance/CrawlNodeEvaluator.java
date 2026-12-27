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
    private static final int MAX_LEDGE = 128;
    /** How far a roof edge or balcony may stick out. */
    private static final int MAX_OVERHANG = 3;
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
            int out_ = 0; // how far the climber had to lean out so far
            for (int height = 2; height <= MAX_LEDGE && count < out.length; height++) {
                // something hangs over the climber: look for a way out around its edge
                while (out_ <= MAX_OVERHANG && !passable(node.x - side.getStepX() * out_, node.y + height,
                        node.z - side.getStepZ() * out_)) {
                    out_++;
                }
                if (out_ > MAX_OVERHANG) break;
                int lx = x - side.getStepX() * out_;
                int lz = z - side.getStepZ() * out_;
                if (passable(lx, node.y + height, lz) && !passable(lx, node.y + height - 1, lz)) {
                    Node ledge = getNode(lx, node.y + height, lz);
                    if (!ledge.closed) {
                        ledge.type = BlockPathTypes.WALKABLE;
                        ledge.costMalus = Math.max(ledge.costMalus, height * 0.25F);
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
