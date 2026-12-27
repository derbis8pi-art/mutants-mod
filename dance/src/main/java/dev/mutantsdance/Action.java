package dev.mutantsdance;

/** One-shot animations. Length and hit moment are in ticks (20 per second). */
public enum Action {
    NONE(null, 0, -1),
    SCREAM("scream", 28, -1),
    FALL("fall_to_4legs", 20, -1),
    GET_UP("get_up", 42, -1),
    CLAW("attack_claw", 24, 10),
    SLAM("attack_slam", 28, 13),
    BITE("attack_bite", 24, 11),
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
