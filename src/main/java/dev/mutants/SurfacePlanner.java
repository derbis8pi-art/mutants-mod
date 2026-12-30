package dev.mutants;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Finds the cheapest route from A to B for something that walks, crawls through 1-block gaps,
 * holds on to the faces and edges of blocks (walls, ceilings, roof edges) and can break soft blocks.
 * Every step has a penalty and the route with the smallest sum wins (A*).
 * No Minecraft classes here, so it can be tested on its own.
 */
public final class SurfacePlanner {
    public static final int SOLID = 1;
    public static final int BREAKABLE = 2;
    public static final int WATER = 4;
    public static final int DANGER = 8;
    public static final int TALL = 16; // fences and walls also block the cell above

    /* ---------- the penalties: change these to change what the mutant prefers ---------- */
    static final double WALK = 1.0D;
    static final double DIAGONAL = 1.414D;
    static final double CLIMB_UP = 1.0D;     // added to WALK
    static final double CLING = 0.8D;        // added when holding on to a wall
    static final double CEILING = 1.5D;      // added when hanging under a ceiling
    static final double CRAWL = 1.5D;        // added for a 1-block gap
    static final double SWIM = 2.0D;
    static final double BREAK = 8.0D;        // for every block that has to be torn down
    static final double NEAR_DANGER = 4.0D;
    static final double HURTING_FALL = 6.0D; // for every block of a fall beyond 3

    public interface World {
        int flags(int x, int y, int z);
    }

    public static final class Step {
        public final int x, y, z;
        /** low posture, holding on to a surface, plain fall to get here */
        public final boolean crawl, cling, drop;

        Step(int x, int y, int z, boolean crawl, boolean cling, boolean drop) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.crawl = crawl;
            this.cling = cling;
            this.drop = drop;
        }

        @Override
        public String toString() {
            return "(" + x + "," + y + "," + z + (crawl ? " crawl" : "") + (cling ? " cling" : "") + (drop ? " drop" : "") + ")";
        }
    }

    public static final class Route {
        public final List<Step> steps;
        public final double penalty;
        public final boolean complete;

        Route(List<Step> steps, double penalty, boolean complete) {
            this.steps = steps;
            this.penalty = penalty;
            this.complete = complete;
        }
    }

    private static final class Node implements Comparable<Node> {
        final Step step;
        final double g, h;
        final Node from;

        Node(Step step, double g, double h, Node from) {
            this.step = step;
            this.g = g;
            this.h = h;
            this.from = from;
        }

        @Override
        public int compareTo(Node o) {
            int c = Double.compare(g + h, o.g + o.h);
            return c != 0 ? c : Double.compare(h, o.h);
        }
    }

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[][] DIAGONALS = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int MAX_DROP = 8;

    private final World world;
    private final boolean mayBreak;
    private final Map<Long, Integer> seen = new HashMap<>();

    public SurfacePlanner(World world, boolean mayBreak) {
        this.world = world;
        this.mayBreak = mayBreak;
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    private int at(int x, int y, int z) {
        return seen.computeIfAbsent(key(x, y, z), k -> world.flags(x, y, z));
    }

    private boolean solid(int x, int y, int z) {
        return (at(x, y, z) & SOLID) != 0;
    }

    /** Can a body be here without breaking anything? */
    private boolean open(int x, int y, int z) {
        return (at(x, y, z) & (SOLID | DANGER)) == 0 && (at(x, y - 1, z) & TALL) == 0;
    }

    /** Open, or a soft block that can be torn down. */
    private boolean enterable(int x, int y, int z) {
        if (open(x, y, z)) return true;
        int f = at(x, y, z);
        return mayBreak && (f & BREAKABLE) != 0 && (f & DANGER) == 0;
    }

    private boolean grounded(int x, int y, int z) {
        return solid(x, y - 1, z);
    }

    /**
     * Can the mutant simply run in a straight line from where it is to the target, at any angle?
     * Single steps up (a hill, stairs) and drops of up to 3 are fine; walls, pillars, roofs,
     * gaps with no bottom, water and danger are not.
     *
     * @param flat no steps up or down at all (for cutting the corners of a planned route)
     */
    public boolean straight(double x, double y, double z, double tx, double ty, double tz, boolean flat) {
        int floor = (int) Math.floor(y + 0.2D);
        double dx = tx - x, dz = tz - z;
        int samples = (int) Math.ceil(Math.sqrt(dx * dx + dz * dz) / 0.2D);
        int[] before = footprint(x, z);
        if (!supported(before, floor) || !clear(before, floor)) return false;
        for (int i = 1; i <= samples; i++) {
            int[] now = footprint(x + dx * i / samples, z + dz * i / samples);
            if (any(now, floor, SOLID)) {
                // one block up: not over a fence, and with room above the head to get there
                if (flat || any(now, floor, TALL)) return false;
                floor++;
                if (!clear(before, floor)) return false;
            } else {
                for (int down = 0; !supported(now, floor); down++) {
                    if (flat || down == 3) return false;
                    floor--;
                }
            }
            if (!clear(now, floor)) return false;
            before = now;
        }
        double above = ty - floor;
        return flat ? Math.abs(above) < 0.6D : above > -1.2D && above < 1.6D;
    }

    /** The columns a 0.6 wide body covers: min x, max x, min z, max z. */
    private static int[] footprint(double x, double z) {
        return new int[] {(int) Math.floor(x - 0.3D), (int) Math.floor(x + 0.3D),
                (int) Math.floor(z - 0.3D), (int) Math.floor(z + 0.3D)};
    }

    private boolean any(int[] f, int y, int flag) {
        for (int x = f[0]; x <= f[1]; x++) {
            for (int z = f[2]; z <= f[3]; z++) {
                if ((at(x, y, z) & flag) != 0) return true;
            }
        }
        return false;
    }

    private boolean supported(int[] f, int y) {
        return any(f, y - 1, SOLID | WATER | DANGER); // water and lava are then turned down by clear()
    }

    /** Room for a standing body, with nothing harmful or wet around the feet. */
    private boolean clear(int[] f, int y) {
        for (int x = f[0]; x <= f[1]; x++) {
            for (int z = f[2]; z <= f[3]; z++) {
                if (!open(x, y, z) || !open(x, y + 1, z) || (at(x, y, z) & WATER) != 0) return false;
                if (((at(x, y - 1, z) | at(x, y, z)) & DANGER) != 0) return false;
            }
        }
        return true;
    }

    /** Is there a face or an edge of a block to hold on to? */
    private boolean attached(int x, int y, int z, int height) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = -1; dy <= height; dy++) {
                    int away = (dx != 0 ? 1 : 0) + (dz != 0 ? 1 : 0) + (dy < 0 || dy == height ? 1 : 0);
                    if (away >= 1 && away <= 2 && solid(x + dx, y + dy, z + dz)) return true;
                }
            }
        }
        return false;
    }

    private boolean wallNear(int x, int y, int z) {
        for (int[] s : SIDES) {
            if (solid(x + s[0], y, z + s[1]) || solid(x + s[0], y - 1, z + s[1])) return true;
        }
        return false;
    }

    /** The penalty for moving into a cell, or a negative number when the body cannot be there. */
    private Step enter(int x, int y, int z, double[] penalty) {
        if (!enterable(x, y, z)) return null;
        boolean crawl = !open(x, y + 1, z);
        double extra = 0.0D;
        if (!open(x, y, z)) extra += BREAK;
        boolean ground = grounded(x, y, z);
        boolean water = (at(x, y, z) & WATER) != 0;
        boolean cling = !ground && !water;
        if (cling) {
            if (!attached(x, y, z, crawl ? 1 : 2)) return null;
            extra += wallNear(x, y, z) ? CLING : CEILING;
        }
        if (crawl) extra += CRAWL;
        if (water) extra += SWIM;
        for (int[] s : SIDES) {
            if ((at(x + s[0], y, z + s[1]) & DANGER) != 0 || (at(x + s[0], y - 1, z + s[1]) & DANGER) != 0) {
                extra += NEAR_DANGER;
                break;
            }
        }
        penalty[0] = extra;
        return new Step(x, y, z, crawl, cling, false);
    }

    private static double estimate(int x, int y, int z, int tx, int ty, int tz) {
        int dx = Math.abs(x - tx), dz = Math.abs(z - tz);
        return Math.max(dx, dz) + 0.414D * Math.min(dx, dz) + Math.abs(y - ty);
    }

    private static boolean reached(Step s, int tx, int ty, int tz) {
        return Math.abs(s.x - tx) + Math.abs(s.z - tz) <= 1 && Math.abs(s.y - ty) <= 1;
    }

    /**
     * @param budget how many cells may be looked at; when it runs out the route to the cell closest
     *               to the goal is returned, and the search goes on from there later.
     * @return null when there is no way to get any closer
     */
    public Route find(int sx, int sy, int sz, int tx, int ty, int tz, int budget) {
        PriorityQueue<Node> queue = new PriorityQueue<>();
        Map<Long, Double> best = new HashMap<>();
        boolean startCrawl = !open(sx, sy + 1, sz);
        Node start = new Node(new Step(sx, sy, sz, startCrawl, !grounded(sx, sy, sz), false), 0.0D,
                estimate(sx, sy, sz, tx, ty, tz), null);
        queue.add(start);
        best.put(key(sx, sy, sz), 0.0D);
        Node closest = start;
        double[] extra = new double[1];

        while (!queue.isEmpty() && budget-- > 0) {
            Node node = queue.poll();
            Step s = node.step;
            if (node.g > best.get(key(s.x, s.y, s.z))) continue;
            if (reached(s, tx, ty, tz)) return build(node, true);
            if (node.h < closest.h) closest = node;

            for (int dy = -1; dy <= 1; dy += 2) {
                Step next = enter(s.x, s.y + dy, s.z, extra);
                if (next != null) add(queue, best, node, next, WALK + extra[0] + (dy > 0 ? CLIMB_UP : 0.0D), tx, ty, tz);
            }
            for (int[] d : SIDES) {
                int x = s.x + d[0], z = s.z + d[1];
                Step next = enter(x, s.y, z, extra);
                if (next != null) add(queue, best, node, next, WALK + extra[0], tx, ty, tz);
                else if (open(x, s.y, z) && open(x, s.y + 1, z)) fall(queue, best, node, x, z, tx, ty, tz);
            }
            if (s.cling) fall(queue, best, node, s.x, s.z, tx, ty, tz); // let go
            if (!s.cling) {
                for (int[] d : DIAGONALS) {
                    int x = s.x + d[0], z = s.z + d[1];
                    // no cutting corners
                    if (!open(x, s.y, s.z) || !open(s.x, s.y, z) || !open(x, s.y, z)) continue;
                    if (!s.crawl && (!open(x, s.y + 1, s.z) || !open(s.x, s.y + 1, z))) continue;
                    Step next = enter(x, s.y, z, extra);
                    if (next != null && !next.cling && next.crawl == s.crawl) {
                        add(queue, best, node, next, DIAGONAL + extra[0], tx, ty, tz);
                    }
                }
            }
        }
        return closest.h < start.h - 0.9D ? build(closest, false) : null;
    }

    /** Step off a ledge and drop down. */
    private void fall(PriorityQueue<Node> queue, Map<Long, Double> best, Node node, int x, int z, int tx, int ty, int tz) {
        for (int down = 1; down <= MAX_DROP; down++) {
            int y = node.step.y - down;
            if (!open(x, y, z)) return;
            if (grounded(x, y, z) || (at(x, y, z) & WATER) != 0) {
                double hurt = (at(x, y, z) & WATER) != 0 ? 0 : Math.max(0, down - 3) * HURTING_FALL;
                add(queue, best, node, new Step(x, y, z, false, false, true), WALK + down + hurt, tx, ty, tz);
                return;
            }
        }
    }

    private void add(PriorityQueue<Node> queue, Map<Long, Double> best, Node from, Step to, double cost,
                     int tx, int ty, int tz) {
        double g = from.g + cost;
        long k = key(to.x, to.y, to.z);
        Double old = best.get(k);
        if (old != null && old <= g) return;
        best.put(k, g);
        queue.add(new Node(to, g, estimate(to.x, to.y, to.z, tx, ty, tz), from));
    }

    private static Route build(Node end, boolean complete) {
        List<Step> steps = new ArrayList<>();
        for (Node n = end; n.from != null; n = n.from) steps.add(n.step);
        Collections.reverse(steps);
        return new Route(steps, end.g, complete);
    }
}
