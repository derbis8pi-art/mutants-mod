package dev.mutants;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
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
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.npc.AbstractVillager;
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
import java.util.function.Supplier;

public class MutantEntity extends Monster implements GeoEntity, Supplier<CompoundTag> {
    /** 50 skins, textures skin_01..skin_50. A 1 marks the skins with long hair. */
    private static final String HAIR = "0101010100010010101010111"
            + "0101010101010101100101001";
    public static final int SKINS = HAIR.length();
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

    private int actionTick;
    private final PathFollower follower = new PathFollower(this);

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
        goalSelector.addGoal(2, new MutantCombatGoal(this));
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.7D));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this).setAlertOthers());
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true) {
            @Override
            protected AABB getTargetSearchArea(double distance) {
                return getBoundingBox().inflate(distance, distance, distance); // also players high up
            }
        }.setUnseenMemoryTicks(1200)); // a long climb keeps the player in mind
        targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(this, AbstractVillager.class, true)
                .setUnseenMemoryTicks(1200)); // villagers, traders
        targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(this, IronGolem.class, true)
                .setUnseenMemoryTicks(1200));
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
    }

    public int getVariant() { return Math.floorMod(entityData.get(VARIANT), SKINS); }

    public boolean hasHair() { return HAIR.charAt(getVariant()) == '1'; }
    public Action getAction() { return Action.values()[entityData.get(ACTION)]; }
    public boolean isOnAllFours() { return entityData.get(ALL_FOURS); }
    public void setChasing(boolean chasing) { entityData.set(CHASING, chasing); }

    public boolean isCrawling() { return entityData.get(CRAWLING); }
    public boolean isClimbing() { return entityData.get(CLIMBING); }
    public boolean isChasing() { return entityData.get(CHASING); }
    void setCrawling(boolean crawling) { entityData.set(CRAWLING, crawling); }
    void setClimbing(boolean climbing) { entityData.set(CLIMBING, climbing); }

    /** Get up from crawling, if there is headroom. */
    void standUp() {
        if (fits(isOnAllFours() ? ON_FOURS : STANDING, 0.0D, 0.0D)) setCrawling(false);
    }

    /** How close the centres must be for a hit; big targets such as golems are reached sooner. */
    public double reach(LivingEntity target) { return 1.4D + target.getBbWidth(); }

    /* ---------- the pack ---------- */

    /** Everyone who hears this mutant goes for the same enemy. */
    private void rally(LivingEntity enemy) {
        if (enemy == null || enemy instanceof MutantEntity || !canAttack(enemy)) return;
        for (MutantEntity other : level().getEntitiesOfClass(MutantEntity.class, getBoundingBox().inflate(32.0D, 12.0D, 32.0D))) {
            LivingEntity current = other.getTarget();
            boolean switches = current == null || !current.isAlive() || current instanceof Animal
                    || enemy instanceof IronGolem;
            if (other.isAlive() && switches && other.canAttack(enemy)) other.setTarget(enemy);
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide() && source.getEntity() instanceof LivingEntity attacker) {
            if (!(attacker instanceof MutantEntity) && canAttack(attacker)) setTarget(attacker);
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
        Action action = getAction();
        LivingEntity target = getTarget();
        chase(action, target);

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

    /** Where this mutant is going right now, for add-ons (see {@link PathFollower#describe}). Server side. */
    @Override
    public CompoundTag get() {
        return follower.describe(getTarget());
    }

    /** Moves along the planned route while there is an enemy; otherwise ordinary walking. */
    private void chase(Action action, LivingEntity target) {
        if (target == null || !target.isAlive() || !isChasing() || action == Action.POUNCE || hurtTime > 0) {
            follower.stop(); // also lets knockback and jumps work
            updateCrawling();
            return;
        }
        getNavigation().stop();
        if (action == Action.SCREAM || action == Action.SLAM || action == Action.GET_UP) follower.hold();
        else follower.tick(target);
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

    private boolean solid(BlockPos pos) {
        return !level().getBlockState(pos).getCollisionShape(level(), pos).isEmpty();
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
        setNoGravity(false); // do not stay hanging on a wall
        if (deathTime >= DEATH_TICKS && !level().isClientSide() && !isRemoved()) {
            level().broadcastEntityEvent(this, (byte) 60);
            remove(RemovalReason.KILLED);
        }
    }

    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason,
                                        @Nullable SpawnGroupData data, @Nullable CompoundTag tag) {
        entityData.set(VARIANT, level.getRandom().nextInt(SKINS));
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

        if (isClimbing()) return state.setAndContinue(RawAnimation.begin().thenLoop("climb"));
        if (isCrawling()) return state.setAndContinue(RawAnimation.begin().thenLoop("crawl"));

        Action action = getAction();
        if (action != Action.NONE) return state.setAndContinue(RawAnimation.begin().thenPlayAndHold(action.animation));

        boolean moving = state.isMoving();
        String name;
        if (isOnAllFours()) name = moving ? "run_4legs" : "idle_4legs";
        else if (moving) name = entityData.get(CHASING) ? "run_2legs" : "walk_2legs";
        else name = "idle";
        return state.setAndContinue(RawAnimation.begin().thenLoop(name));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
