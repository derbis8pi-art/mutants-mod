package dev.mutantsdance;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;

public class MutantEntity extends Monster implements GeoEntity {
    public static final String[] VARIANTS = {"dead_bald_green", "dead_hair_blue", "dead_bald_brown", "dead_hair_red"};
    private static final int DEATH_TICKS = 45;

    private static final EntityDataAccessor<Integer> VARIANT = SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ACTION = SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> ALL_FOURS = SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> CHASING = SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.BOOLEAN);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private static final EntityDataAccessor<Boolean> CRAWLING = SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> CLIMBING = SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.BOOLEAN);

    /** Blocks a mutant can tear down, see data/mutants/tags/blocks/breakable.json */
    public static final TagKey<Block> BREAKABLE = BlockTags.create(new ResourceLocation(MutantsMod.ID, "breakable"));
    private static final EntityDimensions STANDING = EntityDimensions.scalable(0.6F, 1.95F);
    private static final EntityDimensions ON_FOURS = EntityDimensions.scalable(0.6F, 1.4F);
    private static final EntityDimensions CRAWL = EntityDimensions.scalable(0.6F, 0.9F);

    private static final EntityDataAccessor<Boolean> DANCING = SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.BOOLEAN);
    private static final int DANCE_TICKS = 160; // 8 seconds

    private int danceTicks;
    private int actionTick;
    private int climbTicks;
    private int overhang;      // 0 none, 1 backing out, 2 rising past it, 3 stepping onto it
    private int overhangTicks;
    private double ceilingY;
    private int breakTicks;
    private BlockPos breaking;
    private Direction climbWay = Direction.NORTH;
    private boolean forcing;   // true when there is no way around and the mutant goes straight at the target

    public MutantEntity(EntityType<? extends MutantEntity> type, Level level) {
        super(type, level);
        setPathfindingMalus(BlockPathTypes.LAVA, -1.0F);
        setPathfindingMalus(BlockPathTypes.DANGER_FIRE, 16.0F);
        setPathfindingMalus(BlockPathTypes.DAMAGE_FIRE, -1.0F);
        // look much further for stairs and ways around before giving up
        getNavigation().setMaxVisitedNodesMultiplier(4.0F);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 30.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.25D)
                .add(Attributes.ATTACK_DAMAGE, 5.0D)
                .add(Attributes.FOLLOW_RANGE, 64.0D);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new DanceGoal(this));
        goalSelector.addGoal(2, new MutantCombatGoal(this));
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.7D));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true) {
            @Override
            protected AABB getTargetSearchArea(double distance) {
                return getBoundingBox().inflate(distance, distance, distance); // also players high up
            }
        }.setUnseenMemoryTicks(1200)); // a long climb keeps the player in mind
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(VARIANT, 0);
        entityData.define(ACTION, 0);
        entityData.define(ALL_FOURS, false);
        entityData.define(CHASING, false);
        entityData.define(CRAWLING, false);
        entityData.define(CLIMBING, false);
        entityData.define(DANCING, false);
    }

    public int getVariant() { return Math.floorMod(entityData.get(VARIANT), VARIANTS.length); }
    public Action getAction() { return Action.values()[entityData.get(ACTION)]; }
    public boolean isOnAllFours() { return entityData.get(ALL_FOURS); }
    public void setChasing(boolean chasing) { entityData.set(CHASING, chasing); }

    public boolean isCrawling() { return entityData.get(CRAWLING); }
    public boolean isClimbing() { return entityData.get(CLIMBING); }
    public boolean isChasing() { return entityData.get(CHASING); }

    public void setForcing(boolean forcing) { this.forcing = forcing; }

    /** How close the centres must be for a hit; big targets such as golems are reached sooner. */
    public double reach(LivingEntity target) { return 1.4D + target.getBbWidth(); }

    /* ---------- the squat dance ---------- */

    public boolean isDancing() { return entityData.get(DANCING); }

    public void startDance() {
        if (level().isClientSide() || !isAlive()) return;
        danceTicks = DANCE_TICKS;
        entityData.set(DANCING, true);
        getNavigation().stop();
    }

    private void stopDance() {
        danceTicks = 0;
        entityData.set(DANCING, false);
    }

    /** Starts a dance and invites the idle mutants standing nearby. */
    private void startParty() {
        for (MutantEntity other : level().getEntitiesOfClass(MutantEntity.class, getBoundingBox().inflate(10.0D, 4.0D, 10.0D))) {
            LivingEntity enemy = other.getTarget();
            if (enemy == null || !enemy.isAlive()) other.startDance();
        }
    }

    private void updateDance() {
        LivingEntity enemy = getTarget();
        boolean busy = enemy != null && enemy.isAlive();
        if (isDancing()) {
            if (busy || hurtTime > 0 || --danceTicks <= 0) stopDance();
        } else if (!busy && onGround() && !isInWater() && random.nextInt(600) == 0) {
            startParty();
        }
    }

    /** Right click to make them dance. */
    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return super.mobInteract(player, hand);
        if (!level().isClientSide()) startParty();
        return InteractionResult.sidedSuccess(level().isClientSide());
    }

    /** A victory dance over a defeated player. */
    @Override
    public boolean killedEntity(ServerLevel level, LivingEntity victim) {
        boolean result = super.killedEntity(level, victim);
        if (victim instanceof Player) {
            setTarget(null);
            startParty();
        }
        return result;
    }

    /* ---------- the pack ---------- */

    /** Everyone who hears this mutant goes for the same enemy. */
    private void rally(LivingEntity enemy) {
        if (!(enemy instanceof Player) || !canAttack(enemy)) return;
        for (MutantEntity other : level().getEntitiesOfClass(MutantEntity.class, getBoundingBox().inflate(32.0D, 12.0D, 32.0D))) {
            LivingEntity current = other.getTarget();
            boolean switches = current == null || !current.isAlive();
            if (other.isAlive() && switches && other.canAttack(enemy)) other.setTarget(enemy);
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide() && source.getEntity() instanceof LivingEntity attacker) {
            if (attacker instanceof Player && canAttack(attacker)) setTarget(attacker);
            rally(attacker);
        }
        return hurt;
    }

    /* ---------- not walking off roofs ---------- */

    @Override
    public int getMaxFallDistance() {
        return 3;
    }

    /** Is there ground (and no lava or fire) on the straight line towards the target? */
    public boolean safeToward(LivingEntity target) {
        Vec3 line = new Vec3(target.getX() - getX(), 0.0D, target.getZ() - getZ());
        double length = Math.min(line.length(), 3.0D);
        if (length < 0.5D) return true;
        Vec3 step = line.normalize();
        for (double d = 0.5D; d <= length; d += 0.5D) {
            BlockPos at = BlockPos.containing(getX() + step.x * d, getY() + 0.1D, getZ() + step.z * d);
            if (solid(at)) return true;                  // a wall: that is for climbing or breaking
            boolean ground = false;
            for (int down = 0; down <= 4 && !ground; down++) {
                BlockPos below = at.below(down);
                BlockState state = level().getBlockState(below);
                FluidState fluid = level().getFluidState(below);
                if (fluid.is(FluidTags.LAVA) || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)) return false;
                ground = solid(below) || fluid.is(FluidTags.WATER);
            }
            if (!ground) return false;
        }
        return true;
    }

    public void startAction(Action action) {
        entityData.set(ACTION, action.ordinal());
        actionTick = 0;
        if (action == Action.SCREAM) {
            playSound(MutantsMod.SCREAM.get(), 1.8F, getVoicePitch());
            rally(getTarget());
        } else if (action == Action.CLAW || action == Action.SLAM || action == Action.BITE || action == Action.POUNCE) {
            playSound(MutantsMod.ATTACK.get(), 1.0F, getVoicePitch());
        }
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        updateDance();
        updateCrawling();
        handleObstacles();
        Action action = getAction();
        LivingEntity target = getTarget();

        if (action == Action.NONE) {
            if (isOnAllFours() && (target == null || !target.isAlive())) startAction(Action.GET_UP);
            return;
        }

        actionTick++;
        if (action == Action.SCREAM || action == Action.SLAM || action == Action.GET_UP) getNavigation().stop();

        if (target != null && target.isAlive()) {
            getLookControl().setLookAt(target, 30.0F, 30.0F);
            if (action == Action.POUNCE && actionTick == Action.POUNCE_JUMP_TICK && onGround()) {
                Vec3 jump = target.position().subtract(position()).multiply(1, 0, 1).normalize().scale(0.9D);
                setDeltaMovement(jump.x, 0.45D, jump.z);
            }
            if (actionTick == action.hitTick && distanceTo(target) < reach(target) + 0.8D && hasLineOfSight(target)) {
                doHurtTarget(target);
            }
        }

        if (actionTick >= action.length) {
            if (action == Action.FALL) entityData.set(ALL_FOURS, true);
            if (action == Action.GET_UP) entityData.set(ALL_FOURS, false);
            startAction(Action.NONE);
        }
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (ALL_FOURS.equals(key) || CRAWLING.equals(key)) refreshDimensions();
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        if (isCrawling()) return CRAWL;
        return isOnAllFours() ? ON_FOURS : STANDING;
    }

    /* ---------- crawling through 1-block gaps ---------- */

    private boolean fits(EntityDimensions size, double dx, double dz) {
        AABB box = size.makeBoundingBox(position().add(dx, 0.0D, dz)).deflate(0.01D);
        return level().noCollision(this, box);
    }

    private void updateCrawling() {
        if (isClimbing() && !isCrawling()) return;
        double dx = 0.0D;
        double dz = 0.0D;
        if (getMoveControl().hasWanted()) {
            Vec3 way = new Vec3(getMoveControl().getWantedX() - getX(), 0.0D, getMoveControl().getWantedZ() - getZ());
            if (way.lengthSqr() > 0.01D) {
                way = way.normalize().scale(0.6D);
                dx = way.x;
                dz = way.z;
            }
        }
        EntityDimensions upright = isOnAllFours() ? ON_FOURS : STANDING;
        boolean blockedAhead = !fits(upright, dx, dz) && fits(CRAWL, dx, dz);
        if (!isCrawling()) {
            if (blockedAhead) entityData.set(CRAWLING, true);
        } else if (!blockedAhead && fits(upright, 0.0D, 0.0D)) {
            entityData.set(CRAWLING, false);
        }
    }

    /* ---------- climbing 2-3 block walls and breaking soft blocks ---------- */

    private boolean solid(BlockPos pos) {
        return !level().getBlockState(pos).getCollisionShape(level(), pos).isEmpty();
    }

    private void handleObstacles() {
        LivingEntity target = getTarget();
        if (target == null || !target.isAlive() || !isChasing()) {
            stopClimbing();
            stopBreaking();
            return;
        }

        // if the route says "up this ledge", climb towards that node, otherwise towards the target
        BlockPos ledge = null;
        var route = getNavigation().getPath();
        if (route != null && !route.isDone() && route.getNextNodePos().getY() - Math.floor(getY() + 0.5D) >= 2) {
            ledge = route.getNextNodePos();
        }
        Direction way = climbTicks > 0 ? climbWay
                : ledge != null ? Direction.getNearest(ledge.getX() + 0.5D - getX(), 0.0D, ledge.getZ() + 0.5D - getZ())
                : Direction.getNearest(target.getX() - getX(), 0.0D, target.getZ() - getZ());

        if (climbTicks > 0 && getY() > target.getY() + 4.0D) {
            stopClimbing(); // already well above the enemy: this is the wrong wall
            return;
        }

        if (overhang != 0) {
            passOverhang();
            return;
        }

        // the route leads up onto a roof edge right over the mutant: there is no wall to push against
        if (climbTicks == 0 && ledge != null && underRoofEdge(ledge)) {
            Direction inward = wallSide();
            if (inward != null) {
                climbWay = inward;
                ceilingY = ledge.getY() - 0.01D;
                overhang = 1;
                overhangTicks = 0;
                entityData.set(CLIMBING, true);
                passOverhang();
                return;
            }
        }

        if (climbTicks > 0 && !roomAbove()) {
            // something hangs over the climber: go out from under it
            overhang = 1;
            overhangTicks = 0;
            ceilingY = getY() + getBbHeight();
            passOverhang();
            return;
        }

        if (climbTicks > 0) {
            climbTicks--;
            double up = horizontalCollision ? 0.22D : getDeltaMovement().y;
            setDeltaMovement(way.getStepX() * 0.15D, up, way.getStepZ() * 0.15D);
            fallDistance = 0.0F;
            if (climbTicks == 0) stopClimbing();
        }

        if (breaking != null) {
            tickBreaking();
            return;
        }
        if (!horizontalCollision || (!forcing && ledge == null && climbTicks == 0)) return;

        BlockPos front = BlockPos.containing(getX() + way.getStepX() * 0.65D, getY() + 0.1D, getZ() + way.getStepZ() * 0.65D);
        if (forcing && findBreakable(front)) return;

        // a 1-block step is a normal jump; anything taller is climbed, however high it goes
        boolean wall = solid(front) && solid(front.above());
        if (roomAbove() && (wall || climbTicks > 0)) {
            climbTicks = 8;
            climbWay = way;
            entityData.set(CLIMBING, true);
        }
    }

    private boolean roomAbove() {
        return level().noCollision(this, getBoundingBox().move(0.0D, 0.3D, 0.0D));
    }

    private boolean underRoofEdge(BlockPos ledge) {
        double dx = ledge.getX() + 0.5D - getX();
        double dz = ledge.getZ() + 0.5D - getZ();
        return dx * dx + dz * dz < 1.5D && !level().noCollision(this,
                getBoundingBox().expandTowards(0.0D, ledge.getY() - getY(), 0.0D));
    }

    /** The side on which the nearest wall stands, if there is one close by. */
    private Direction wallSide() {
        BlockPos feet = BlockPos.containing(getX(), getY() + 0.1D, getZ());
        for (int far = 1; far <= 4; far++) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (solid(feet.relative(side, far)) && solid(feet.relative(side, far).above())) return side;
            }
        }
        return null;
    }

    /** Roof edges, cornices and balconies: back out, climb past the edge, step onto it. */
    private void passOverhang() {
        getNavigation().stop();
        fallDistance = 0.0F;
        overhangTicks++;
        int x = climbWay.getStepX();
        int z = climbWay.getStepZ();
        if (overhang == 1) {
            setDeltaMovement(-x * 0.15D, 0.0D, -z * 0.15D);
            if (level().noCollision(this,
                    getBoundingBox().expandTowards(0.0D, Math.max(1.5D, ceilingY + 0.5D - getY()), 0.0D))) {
                overhang = 2;
                overhangTicks = 0;
            } else if (overhangTicks > 40) {
                stopClimbing(); // a ceiling, not an edge
            }
        } else if (overhang == 2) {
            setDeltaMovement(0.0D, 0.22D, 0.0D);
            if (getY() > ceilingY && level().noCollision(this, getBoundingBox().move(x * 0.8D, 0.0D, z * 0.8D))) {
                overhang = 3;
                overhangTicks = 0;
            } else if (overhangTicks > 600 || !roomAbove()) {
                stopClimbing();
            }
        } else {
            setDeltaMovement(x * 0.2D, 0.0D, z * 0.2D);
            boolean landed = !level().noCollision(this, getBoundingBox().move(0.0D, -0.2D, 0.0D));
            if (overhangTicks > 25 || (overhangTicks > 6 && landed)) stopClimbing();
        }
    }

    public String debugState() {
        return "ticks=" + climbTicks + " over=" + overhang + " move=" + getDeltaMovement() + " ground=" + onGround()
                + " jump=" + jumping + " water=" + isInWater() + " forcing=" + forcing;
    }

    private void stopClimbing() {
        overhang = 0;
        climbTicks = 0;
        entityData.set(CLIMBING, false);
    }

    private boolean findBreakable(BlockPos front) {
        if (!ForgeEventFactory.getMobGriefingEvent(level(), this)) return false;
        for (int y = 0; y < (isCrawling() ? 1 : 2); y++) {
            BlockPos pos = front.above(y);
            if (solid(pos) && level().getBlockState(pos).is(BREAKABLE)) {
                breaking = pos;
                breakTicks = 0;
                return true;
            }
        }
        return false;
    }

    private void tickBreaking() {
        BlockState state = level().getBlockState(breaking);
        if (!state.is(BREAKABLE) || breaking.distToCenterSqr(position()) > 6.0D) {
            stopBreaking();
            return;
        }
        // glass gives way fast, wood takes longer
        int needed = 10 + (int) (state.getDestroySpeed(level(), breaking) * 15.0F);
        breakTicks++;
        if (breakTicks % 8 == 0) {
            swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            playSound(state.getSoundType().getHitSound(), 1.0F, 0.8F);
        }
        level().destroyBlockProgress(getId(), breaking, breakTicks * 10 / needed);
        if (breakTicks >= needed) {
            level().destroyBlock(breaking, true, this);
            stopBreaking();
        }
    }

    private void stopBreaking() {
        if (breaking != null) level().destroyBlockProgress(getId(), breaking, -1);
        breaking = null;
        breakTicks = 0;
    }

    @Override
    protected PathNavigation createNavigation(Level level) {
        return new CrawlNavigation(this, level);
    }

    @Override
    protected SoundEvent getAmbientSound() { return MutantsMod.AMBIENT.get(); }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) { return MutantsMod.HURT.get(); }

    @Override
    protected SoundEvent getDeathSound() { return MutantsMod.DEATH.get(); }

    @Override
    protected void tickDeath() {
        deathTime++;
        if (deathTime >= DEATH_TICKS && !level().isClientSide() && !isRemoved()) {
            level().broadcastEntityEvent(this, (byte) 60);
            remove(RemovalReason.KILLED);
        }
    }

    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason,
                                        @Nullable SpawnGroupData data, @Nullable CompoundTag tag) {
        entityData.set(VARIANT, level.getRandom().nextInt(VARIANTS.length));
        return super.finalizeSpawn(level, difficulty, reason, data, tag);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Variant", getVariant());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(VARIANT, tag.getInt("Variant"));
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 4, this::animate));
    }

    private PlayState animate(AnimationState<MutantEntity> state) {
        if (isDeadOrDying()) return state.setAndContinue(RawAnimation.begin().thenPlayAndHold("death"));

        if (isDancing()) return state.setAndContinue(RawAnimation.begin().thenLoop("dance"));
        if (isClimbing()) return state.setAndContinue(RawAnimation.begin().thenLoop("climb"));
        if (isCrawling()) return state.setAndContinue(RawAnimation.begin().thenLoop("crawl"));

        Action action = getAction();
        if (action != Action.NONE) return state.setAndContinue(RawAnimation.begin().thenPlayAndHold(action.animation));

        boolean moving = state.isMoving();
        String name;
        if (isOnAllFours()) name = moving ? "run_4legs" : "idle_4legs";
        else if (moving) name = "walk_2legs";
        else name = "idle";
        return state.setAndContinue(RawAnimation.begin().thenLoop(name));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
