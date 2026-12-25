package dev.mutants;

import net.minecraft.nbt.CompoundTag;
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
    public static final String[] VARIANTS = {"mutant_main", "mutant_tshirt", "mutant_hat", "mutant_cap"};
    private static final int DEATH_TICKS = 45;

    private static final EntityDataAccessor<Integer> VARIANT = SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ACTION = SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> ALL_FOURS = SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> CHASING = SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.BOOLEAN);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private int actionTick;

    public MutantEntity(EntityType<? extends MutantEntity> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 30.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.23D)
                .add(Attributes.ATTACK_DAMAGE, 5.0D)
                .add(Attributes.FOLLOW_RANGE, 32.0D);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(2, new MutantCombatGoal(this));
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.7D));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(VARIANT, 0);
        entityData.define(ACTION, 0);
        entityData.define(ALL_FOURS, false);
        entityData.define(CHASING, false);
    }

    public int getVariant() { return Math.floorMod(entityData.get(VARIANT), VARIANTS.length); }
    public Action getAction() { return Action.values()[entityData.get(ACTION)]; }
    public boolean isOnAllFours() { return entityData.get(ALL_FOURS); }
    public void setChasing(boolean chasing) { entityData.set(CHASING, chasing); }

    public void startAction(Action action) {
        entityData.set(ACTION, action.ordinal());
        actionTick = 0;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        Action action = getAction();
        LivingEntity target = getTarget();

        if (action == Action.NONE) {
            if (isOnAllFours() && (target == null || !target.isAlive())) startAction(Action.GET_UP);
            return;
        }

        actionTick++;
        if (action != Action.POUNCE) getNavigation().stop();

        if (target != null && target.isAlive()) {
            getLookControl().setLookAt(target, 30.0F, 30.0F);
            if (action == Action.POUNCE && actionTick == Action.POUNCE_JUMP_TICK && onGround()) {
                Vec3 jump = target.position().subtract(position()).multiply(1, 0, 1).normalize().scale(0.9D);
                setDeltaMovement(jump.x, 0.45D, jump.z);
            }
            if (actionTick == action.hitTick && distanceTo(target) < 3.0F && hasLineOfSight(target)) {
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
        if (ALL_FOURS.equals(key)) refreshDimensions();
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        EntityDimensions size = super.getDimensions(pose);
        return isOnAllFours() ? size.scale(1.25F, 0.6F) : size;
    }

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
