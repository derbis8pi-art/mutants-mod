package dev.mutants;

/** One-shot animations. Length and hit moment are in ticks (20 per second). */
public enum Action {
    NONE(null, 0, -1),
    SCREAM("scream", 42, -1),
    FALL("fall_to_4legs", 30, -1),
    GET_UP("get_up", 42, -1),
    CLAW("attack_claw", 33, 14),
    SLAM("attack_slam", 33, 16),
    BITE("attack_bite", 33, 15),
    POUNCE("attack_pounce", 42, 23);

    public static final int POUNCE_JUMP_TICK = 15;

    public final String animation;
    public final int length;
    public final int hitTick;

    Action(String animation, int length, int hitTick) {
        this.animation = animation;
        this.length = length;
        this.hitTick = hitTick;
    }
}
