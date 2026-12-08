package com.icemaster1294.hnntraining;

import com.icemaster1294.hnntraining.entity.SystemGlitchEntity;
import net.minecraft.core.registries.Registries;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.entity.EntityAttributeModificationEvent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

@Mod(HnnTraining.MODID)
public class HnnTraining {
    public static final String MODID = "hnntraining";

    private static final String PROTOCOL = "1";
    /** Carries the small, frequent fight-progress updates (wave / mobs left) so the full block-entity sync is not repeated. */
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(new ResourceLocation("hnntraining", "main"),
        () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, MODID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MODID);
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, MODID);

    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MODID);

    public static final RegistryObject<EntityType<SystemGlitchEntity>> SYSTEM_GLITCH = ENTITIES.register("system_glitch",
        () -> EntityType.Builder.of(SystemGlitchEntity::new, MobCategory.MONSTER).sized(0.6f, 1.95f).clientTrackingRange(8).build("system_glitch"));

    public static final RegistryObject<TrainingPedestalBlock> PEDESTAL = BLOCKS.register("training_pedestal", TrainingPedestalBlock::new);
    public static final RegistryObject<Item> PEDESTAL_ITEM = ITEMS.register("training_pedestal",
        () -> new BlockItem(PEDESTAL.get(), new Item.Properties()));

    public static final RegistryObject<BlockEntityType<TrainingPedestalBE>> PEDESTAL_BE = BLOCK_ENTITIES.register("training_pedestal",
        () -> BlockEntityType.Builder.of(TrainingPedestalBE::new, PEDESTAL.get()).build(null));

    public static final RegistryObject<MenuType<TrainingPedestalMenu>> MENU = MENUS.register("training_pedestal",
        () -> IForgeMenuType.create(TrainingPedestalMenu::new));

    public HnnTraining() {
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        MENUS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(this::attributes);
        bus.addListener(this::modifyAttributes);
        bus.addListener(this::buildTabs);
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, TrainingConfig.SPEC);
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, TrainingConfig.CLIENT_SPEC);
        CHANNEL.registerMessage(0, FightProgressPacket.class, FightProgressPacket::encode, FightProgressPacket::decode, FightProgressPacket::handle);
    }

    /** Passive mobs (animals, fish, bats - modded ones too) have no attack damage attribute; they need one to be able to bite (see RetaliationGoal). */
    private void modifyAttributes(EntityAttributeModificationEvent event) {
        for (EntityType<? extends LivingEntity> type : event.getTypes()) {
            boolean passive = type == EntityType.SNOW_GOLEM || switch (type.getCategory()) {
                case CREATURE, AMBIENT, WATER_CREATURE, UNDERGROUND_WATER_CREATURE, WATER_AMBIENT -> true;
                default -> false;
            };
            if (passive && !event.has(type, Attributes.ATTACK_DAMAGE)) event.add(type, Attributes.ATTACK_DAMAGE, 3.0);
        }
    }

    private void attributes(EntityAttributeCreationEvent event) {
        event.put(SYSTEM_GLITCH.get(), SystemGlitchEntity.createAttributes().build());
    }

    private void buildTabs(BuildCreativeModeTabContentsEvent event) {
        // Hostile Neural Networks' own creative tab (its registry id is hostilenetworks:tab)
        if (event.getTabKey().location().equals(new ResourceLocation("hostilenetworks", "tab"))) {
            event.accept(PEDESTAL_ITEM);
        }
    }
}
