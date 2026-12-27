package dev.mutantsdance;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.entity.SpawnPlacementRegisterEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

@Mod(MutantsMod.ID)
public class MutantsMod {
    public static final String ID = "mutantsdance";

    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, ID);
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, ID);

    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, ID);

    public static final RegistryObject<SoundEvent> AMBIENT = sound("ambient");
    public static final RegistryObject<SoundEvent> SCREAM = sound("scream");
    public static final RegistryObject<SoundEvent> ATTACK = sound("attack");
    public static final RegistryObject<SoundEvent> HURT = sound("hurt");
    public static final RegistryObject<SoundEvent> DEATH = sound("death");
    public static final RegistryObject<SoundEvent> DANCE = sound("dance");

    private static RegistryObject<SoundEvent> sound(String name) {
        String path = "entity.mutant." + name;
        return SOUNDS.register(path, () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ID, path)));
    }

    public static final RegistryObject<EntityType<MutantEntity>> MUTANT = ENTITIES.register("mutant",
            () -> EntityType.Builder.of(MutantEntity::new, MobCategory.MONSTER)
                    .sized(0.6F, 1.95F).clientTrackingRange(10).build(ID + ":mutant"));

    public static final RegistryObject<Item> SPAWN_EGG = ITEMS.register("mutant_spawn_egg",
            () -> new ForgeSpawnEggItem(MUTANT, 0x94988F, 0xE8C33A, new Item.Properties()));

    public MutantsMod() {
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        ENTITIES.register(bus);
        ITEMS.register(bus);
        SOUNDS.register(bus);
        bus.addListener(this::attributes);
        bus.addListener(this::placements);
        bus.addListener(this::creativeTab);
    }

    private void attributes(EntityAttributeCreationEvent event) {
        event.put(MUTANT.get(), MutantEntity.createAttributes().build());
    }

    private void placements(SpawnPlacementRegisterEvent event) {
        event.register(MUTANT.get(), SpawnPlacements.Type.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                Monster::checkMonsterSpawnRules, SpawnPlacementRegisterEvent.Operation.REPLACE);
    }

    private void creativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(SPAWN_EGG);
        }
    }
}
