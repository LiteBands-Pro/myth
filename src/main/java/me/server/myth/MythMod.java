package me.server.myth;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.serialization.Codec;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.equipment.ArmorMaterial;
import net.minecraft.world.item.equipment.ArmorType;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.monster.Monster;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.core.particles.ParticleOptions;
import java.util.function.IntPredicate;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.Consumer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

public class MythMod implements ModInitializer {

    public static final String[] BOSS_IDS = {"guardian", "frost_titan", "inferno_lord", "storm_king", "void_queen", "crimson_reaper", "stone_colossus"};
    public static final List<EntityType<MythGuardian>> BOSS_TYPES = new ArrayList<>();
    private static final int[] BOSS_HEALTH = {500, 700, 600, 800, 1000, 850, 1024};

    static final AttachmentType<Integer> MANA = AttachmentRegistry.create(
            id("mana"), b -> b.persistent(Codec.INT).copyOnDeath());
    private static final AttachmentType<Integer> MAX_MANA = AttachmentRegistry.create(
            id("max_mana"), b -> b.persistent(Codec.INT).copyOnDeath());
    private static final AttachmentType<Long> REVIVE_AT = AttachmentRegistry.create(
            id("revive_at"), b -> b.persistent(Codec.LONG).copyOnDeath());

    private static final ArmorMaterial PHOENIX = new ArmorMaterial(
            40,
            Map.of(ArmorType.HELMET, 5, ArmorType.CHESTPLATE, 10, ArmorType.LEGGINGS, 8, ArmorType.BOOTS, 4),
            15,
            SoundEvents.ARMOR_EQUIP_NETHERITE,
            4.0f,
            0.1f,
            ItemTags.REPAIRS_NETHERITE_ARMOR,
            ResourceKey.create(EquipmentAssets.ROOT_ID, id("phoenix")));

    private static final ArmorMaterial FROST = new ArmorMaterial(
            40, Map.of(ArmorType.HELMET, 3, ArmorType.CHESTPLATE, 7, ArmorType.LEGGINGS, 5, ArmorType.BOOTS, 2),
            15, SoundEvents.ARMOR_EQUIP_NETHERITE, 1.0f, 0.1f, ItemTags.REPAIRS_NETHERITE_ARMOR,
            ResourceKey.create(EquipmentAssets.ROOT_ID, id("frost")));

    private static final ArmorMaterial STORM = new ArmorMaterial(
            40, Map.of(ArmorType.HELMET, 4, ArmorType.CHESTPLATE, 9, ArmorType.LEGGINGS, 7, ArmorType.BOOTS, 4),
            15, SoundEvents.ARMOR_EQUIP_NETHERITE, 3.0f, 0.1f, ItemTags.REPAIRS_NETHERITE_ARMOR,
            ResourceKey.create(EquipmentAssets.ROOT_ID, id("storm")));

    private static final ArmorMaterial CELESTIAL = new ArmorMaterial(
            40, Map.of(ArmorType.HELMET, 6, ArmorType.CHESTPLATE, 11, ArmorType.LEGGINGS, 8, ArmorType.BOOTS, 5),
            15, SoundEvents.ARMOR_EQUIP_NETHERITE, 5.0f, 0.1f, ItemTags.REPAIRS_NETHERITE_ARMOR,
            ResourceKey.create(EquipmentAssets.ROOT_ID, id("celestial")));

    private static final class State {
        boolean shieldsOn, noFall;
        int shields = 3;
        long shieldsBackAt, lastBreak;
        final long[] readyAt = new long[48];
        long nullUntil, holeUntil, sneakStart;
        final Map<String, Integer> selected = new HashMap<>();
        boolean sneaking, used, held;
        Vec3 hole;
        ServerLevel holeLevel;
        final List<Entity> displays = new ArrayList<>();

        void hide() {
            displays.forEach(Entity::discard);
            displays.clear();
        }
    }

    private static final AttachmentType<Boolean> BOSS = AttachmentRegistry.create(
            id("boss"), b -> b.persistent(Codec.BOOL));
    private final Map<Mob, ServerBossEvent> bosses = new HashMap<>();
    private Item frostScythe, infernoHammer, mythCore, sigil, charm;
    private Item bloodReaper, earthBreaker, sunSpear, shadowDagger, dragonAxe, frostSigil, infernoSigil, shadowShard;
    private final List<Item> shadowArmor = new ArrayList<>();
    private static final AttachmentType<Integer> BOSS_KIND = AttachmentRegistry.create(
            id("boss_kind"), b -> b.persistent(Codec.INT));
    private static final String[] BOSS_NAMES = {"Myth Guardian", "Frost Titan", "Inferno Lord", "Storm King", "Void Queen",
            "Crimson Reaper", "Stone Colossus"};
    private Item stormSigil, voidSigil, reaperSigil, colossusSigil;
    private final List<Item> frostArmor = new ArrayList<>(), stormArmor = new ArrayList<>(), celestialArmor = new ArrayList<>();
    private static final ArmorMaterial SHADOW = new ArmorMaterial(
            40, Map.of(ArmorType.HELMET, 3, ArmorType.CHESTPLATE, 8, ArmorType.LEGGINGS, 6, ArmorType.BOOTS, 3),
            15, SoundEvents.ARMOR_EQUIP_NETHERITE, 2.0f, 0.1f, ItemTags.REPAIRS_NETHERITE_ARMOR,
            ResourceKey.create(EquipmentAssets.ROOT_ID, id("shadow")));

    // كل أنيميشن يرجع false لما يخلص
    private final List<IntPredicate> animations = new ArrayList<>();

    private final Map<UUID, State> states = new HashMap<>();
    private Item helmet, chestplate, leggings, boots, manaEye, guideBook, voidSword;
    Item soulSword, stormKatana;
    private final Swords swords = new Swords(this);
    private long ticks;

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("myth", path);
    }

    private static Item register(String name, Function<Item.Properties, Item> factory) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id(name));
        return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(new Item.Properties().setId(key)));
    }

    private static Item armor(String name, ArmorType type) {
        return register(name, p -> new Item(p.humanoidArmor(PHOENIX, type).fireResistant()));
    }

    private final class ManaEye extends Item {
        ManaEye(Item.Properties properties) {
            super(properties);
        }

        @Override
        public InteractionResult use(Level level, Player user, InteractionHand hand) {
            if (user instanceof ServerPlayer player) {
                int max = Math.min(1000, maxMana(player) + 5);
                player.setAttached(MAX_MANA, max);
                player.setAttached(MANA, Math.min(max, mana(player) + 5));
                player.getItemInHand(hand).shrink(1);
            }
            return InteractionResult.SUCCESS;
        }
    }

    private final class GuideBook extends Item {
        GuideBook(Item.Properties properties) {
            super(properties);
        }

        @Override
        public InteractionResult use(Level level, Player user, InteractionHand hand) {
            if (user instanceof ServerPlayer player) {
                GuideMenu.open(player, helmet, chestplate, leggings, boots, voidSword, soulSword, stormKatana);
            }
            return InteractionResult.SUCCESS;
        }
    }

    private static Item sword(String name) {
        return register(name, p -> new Item(p.sword(ToolMaterial.NETHERITE, 3.0f, -2.4f).fireResistant()));
    }

    static int mana(ServerPlayer p) {
        return p.getAttachedOrElse(MANA, 100);
    }

    private static int maxMana(ServerPlayer p) {
        return p.getAttachedOrElse(MAX_MANA, 100);
    }

    private static boolean wears(ServerPlayer p, EquipmentSlot slot, Item item) {
        return mana(p) > 0 && p.getItemBySlot(slot).is(item);
    }

    private State state(ServerPlayer p) {
        return states.computeIfAbsent(p.getUUID(), k -> new State());
    }

    @Override
    public void onInitialize() {
        for (String bossId : BOSS_IDS) {
            ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE, id(bossId));
            EntityType<MythGuardian> type = Registry.register(BuiltInRegistries.ENTITY_TYPE, key,
                    EntityType.Builder.of(MythGuardian::new, MobCategory.MONSTER).sized(0.9f, 2.4f).build(key));
            FabricDefaultAttributeRegistry.register(type, Monster.createMonsterAttributes());
            BOSS_TYPES.add(type);
        }

        helmet = register("helmet", p -> new Item(p.humanoidArmor(PHOENIX, ArmorType.HELMET).fireResistant()
                .component(DataComponents.EQUIPPABLE, Equippable.builder(EquipmentSlot.HEAD)
                        .setEquipSound(SoundEvents.ARMOR_EQUIP_NETHERITE).build())));
        chestplate = armor("chestplate", ArmorType.CHESTPLATE);
        leggings = armor("leggings", ArmorType.LEGGINGS);
        boots = armor("boots", ArmorType.BOOTS);
        manaEye = register("mana_eye", ManaEye::new);
        for (String beast : new String[]{"rabbit", "bird", "wolf_fire", "wolf_ice", "wolf_merged", "armor", "magma", "spirit", "hand_right", "hand_left", "roots"}) {
            register("beast_" + beast, Item::new); // أشكال الوحوش (مخفية)
        }
        guideBook = register("guide_book", p -> new GuideBook(p.stacksTo(1)));
        voidSword = sword("void_sword");
        soulSword = sword("soul_sword");
        stormKatana = sword("storm_katana");

        frostScythe = weapon("frost_scythe", "Z: Frost Nova", "V: Ice Lance");
        infernoHammer = weapon("inferno_hammer", "Z: Ground Slam", "V: Fire Burst");
        mythCore = register("myth_core", p -> new Item(p.fireResistant()));
        sigil = register("guardian_sigil", p -> new Sigil(0, p.component(DataComponents.LORE,
                lore("Right click to summon the Myth Guardian"))));
        charm = register("healing_charm", p -> new Charm(p.stacksTo(1).component(DataComponents.LORE,
                lore("Right click: full health and mana (2 min)"))));

        bloodReaper = weapon("blood_reaper", "Z: Blood Harvest", "V: Blood Rage");
        earthBreaker = weapon("earth_breaker", "Z: Earthquake", "V: Titan Leap");
        sunSpear = weapon("sun_spear", "Z: Solar Flare  V: Light Step", "B: Sunfall");
        shadowDagger = weapon("shadow_dagger", "Z: Backstab  V: Vanish", "B: Poison Cloud");
        dragonAxe = weapon("dragon_axe", "Z: Dragon Breath  V: Wing Burst", "B: Dragon Roar");
        frostSigil = register("frost_sigil", p -> new Sigil(1, p));
        infernoSigil = register("inferno_sigil", p -> new Sigil(2, p));
        shadowShard = register("shadow_shard", p -> new Item(p.fireResistant()));
        for (ArmorType type : new ArmorType[]{ArmorType.HELMET, ArmorType.CHESTPLATE, ArmorType.LEGGINGS, ArmorType.BOOTS}) {
            shadowArmor.add(register("shadow_" + type.getName(),
                    p -> new Item(p.humanoidArmor(SHADOW, type).fireResistant())));
        }

        stormSigil = register("storm_sigil", p -> new Sigil(3, p));
        voidSigil = register("void_sigil", p -> new Sigil(4, p));
        reaperSigil = register("reaper_sigil", p -> new Sigil(5, p));
        colossusSigil = register("colossus_sigil", p -> new Sigil(6, p));
        armorSet("frost", FROST, frostArmor);
        armorSet("storm", STORM, stormArmor);
        armorSet("celestial", CELESTIAL, celestialArmor);

        // يرجع شريط الدم بعد إعادة تشغيل السيرفر
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (entity instanceof Mob mob && mob.getAttachedOrElse(BOSS, false)) track(mob);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> tickBosses());
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity.getAttachedOrElse(BOSS, false) && entity.level() instanceof ServerLevel level) {
                dropLoot(level, entity, entity.getAttachedOrElse(BOSS_KIND, 0));
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            bosses.values().forEach(ServerBossEvent::removeAllPlayers);
            bosses.clear();
        });

        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, id("tab"), FabricItemGroup.builder()
                .title(Component.translatable("itemGroup.myth"))
                .icon(() -> new ItemStack(voidSword))
                .displayItems((parameters, output) -> {
                    for (Item item : kit()) output.accept(item);
                })
                .build());

        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> dispatcher.register(
                Commands.literal("myth")
                        // الأوامر تخدم غير في الكرياتيف
                        .requires(source -> source.getPlayer() != null && source.getPlayer().isCreative())
                        .then(Commands.literal("fill").executes(c -> run(c.getSource(), "Mana filled",
                                p -> p.setAttached(MANA, maxMana(p)))))
                        .then(Commands.literal("empty").executes(c -> run(c.getSource(), "Mana emptied",
                                p -> p.setAttached(MANA, 0))))
                        .then(Commands.literal("add")
                                .then(Commands.argument("amount", IntegerArgumentType.integer(1, 1000))
                                        .executes(c -> {
                                            int amount = IntegerArgumentType.getInteger(c, "amount");
                                            return run(c.getSource(), "Added " + amount + " mana", p -> {
                                                int max = Math.min(1000, maxMana(p) + amount);
                                                p.setAttached(MAX_MANA, max);
                                                p.setAttached(MANA, Math.min(max, mana(p) + amount));
                                            });
                                        })))
                        .then(Commands.literal("reset").executes(c -> run(c.getSource(), "Mana reset to 100", p -> {
                            p.setAttached(MAX_MANA, 100);
                            p.setAttached(MANA, 100);
                        })))
                        .then(Commands.literal("cooldowns").executes(c -> run(c.getSource(), "Cooldowns cleared", p -> {
                            State state = state(p);
                            Arrays.fill(state.readyAt, 0L);
                            state.shieldsBackAt = 0L;
                            p.setAttached(REVIVE_AT, 0L);
                            swords.resetCooldowns(p);
                        })))
                        .then(Commands.literal("kit").executes(c -> run(c.getSource(), "Kit given", p -> {
                            for (Item item : kit()) p.getInventory().add(new ItemStack(item));
                        })))));

        PayloadTypeRegistry.playC2S().register(AbilityPayload.TYPE, AbilityPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(AbilityPayload.TYPE,
                (payload, context) -> activate(context.player(), payload.ability()));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            ticks++;
            animations.removeIf(a -> !a.test((int) ticks));
            for (ServerPlayer player : server.getPlayerList().getPlayers()) tick(player);
            swords.tickSkins();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            state(handler.getPlayer()).hide();
            swords.clear(handler.getPlayer());
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            states.values().forEach(State::hide);
            swords.clearAll(server.getPlayerList().getPlayers());
            swords.tickSkins();
        });

        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) ->
                !swords.isDomainBlock(level, pos));

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (entity.getTags().contains("myth_minion") && source.is(DamageTypeTags.IS_FIRE)) return false;
            if (source.getEntity() instanceof ServerPlayer attacker && entity != attacker) swords.onDamage(entity, attacker);
            if (!(entity instanceof ServerPlayer player)) return true;
            if (source.getEntity() != null && swords.isMinionOf(player, source.getEntity())) return false;
            State s = state(player);
            if (s.noFall && source.is(DamageTypeTags.IS_FALL)) {
                s.noFall = false;
                return false;
            }
            // ما تتأذاش من الانفجارات تاعك
            if (source.getEntity() == player && source.is(DamageTypeTags.IS_EXPLOSION)
                    && (wears(player, EquipmentSlot.HEAD, helmet) || wears(player, EquipmentSlot.FEET, boots) || player.getMainHandItem().is(voidSword))) {
                return false;
            }
            if (source.getEntity() != null && swords.absorb(player, source, amount)) return false;
            if (!wears(player, EquipmentSlot.CHEST, chestplate) || nullified(player)) return true;
            if (source.is(DamageTypeTags.IS_FIRE)) return false;
            if (!s.shieldsOn || s.shields == 0 || source.getEntity() == null) return true;
            long now = System.currentTimeMillis();
            if (source.getDirectEntity() instanceof LivingEntity attacker
                    && attacker.getMainHandItem().is(ItemTags.AXES) && now - s.lastBreak > 500) {
                s.lastBreak = now;
                if (s.shields == 3) s.shieldsBackAt = now + 120_000L;
                s.shields--;
                sound(player, SoundEvents.SHIELD_BREAK.value());
            }
            return false;
        });

        // العنقاء
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (!(entity instanceof ServerPlayer player) || !wears(player, EquipmentSlot.CHEST, chestplate)
                    || nullified(player)) return true;
            long now = System.currentTimeMillis();
            if (now < player.getAttachedOrElse(REVIVE_AT, 0L)) return true;
            player.setAttached(REVIVE_AT, now + 20 * 60 * 1000L);
            player.setHealth(player.getMaxHealth());
            player.clearFire();
            animate(player.level(), player.position(), ParticleTypes.TOTEM_OF_UNDYING);
            player.level().sendParticles(ParticleTypes.FLAME,
                    player.getX(), player.getY() + 1, player.getZ(), 200, 0.5, 1, 0.5, 0.1);
            player.displayClientMessage(Component.literal("Phoenix!"), true);
            return false;
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (source.getEntity() instanceof ServerPlayer killer) swords.onDeath(entity, killer);
            // سيف الأرواح: كل قتلة ترجعلك صحة ومانا
            if (entity instanceof Enemy && source.getEntity() instanceof ServerPlayer killer
                    && killer.getMainHandItem().is(soulSword) && !nullified(killer)) {
                killer.heal(4f);
                killer.setAttached(MANA, Math.min(maxMana(killer), mana(killer) + 5));
            }
            if (entity instanceof Enemy && source.getEntity() instanceof ServerPlayer
                    && entity.level() instanceof ServerLevel level && entity.getRandom().nextFloat() < 0.2f) {
                entity.spawnAtLocation(level, new ItemStack(manaEye));
            }
        });
    }

    private List<Item> kit() {
        List<Item> all = new ArrayList<>(List.of(helmet, chestplate, leggings, boots, voidSword, soulSword, stormKatana,
                frostScythe, infernoHammer, manaEye, mythCore, sigil, charm, guideBook,
                bloodReaper, earthBreaker, frostSigil, infernoSigil, shadowShard,
                shadowArmor.get(0), shadowArmor.get(1), shadowArmor.get(2), shadowArmor.get(3), stormSigil, voidSigil, reaperSigil, colossusSigil, sunSpear, shadowDagger, dragonAxe));
        all.addAll(frostArmor);
        all.addAll(stormArmor);
        all.addAll(celestialArmor);
        return all;
    }

    private static int run(CommandSourceStack source, String message, Consumer<ServerPlayer> action) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        action.accept(player);
        player.displayClientMessage(Component.literal(message), false);
        return 1;
    }

    static void sound(ServerPlayer p, net.minecraft.sounds.SoundEvent event) {
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), event, SoundSource.PLAYERS, 1f, 1f);
    }

    private void tick(ServerPlayer p) {
        gestures(p);
        tickHole(p, state(p));
        swords.tick(p, ticks);
        if (ticks % 20 == 0) {
            boolean nulling = state(p).nullUntil > System.currentTimeMillis();
            int value = Math.max(0, Math.min(maxMana(p), mana(p) + (nulling ? -1 : 1)));
            if (value == 0) state(p).nullUntil = 0;
            p.setAttached(MANA, value);
            // طقم الظل: قوة ورؤية ليلية، ومع الشيفت تختفي
            if (shadowSet(p) && !nullified(p)) {
                p.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 40, 0, false, false));
                p.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 300, 0, false, false));
                if (p.isShiftKeyDown()) p.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 40, 0, false, false));
            }
            if (!nullified(p)) setBonus(p);
            // مكافأة الطقم الكامل
            if (fullSet(p) && !nullified(p)) {
                p.addEffect(new MobEffectInstance(MobEffects.SPEED, 40, 1, false, false));
                p.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 40, 0, false, false));
            }
            if (p.getItemBySlot(EquipmentSlot.HEAD).is(helmet) || p.getItemBySlot(EquipmentSlot.CHEST).is(chestplate)
                    || p.getMainHandItem().is(voidSword)
                    || p.getMainHandItem().is(soulSword) || p.getMainHandItem().is(stormKatana)
                    || p.getMainHandItem().is(frostScythe) || p.getMainHandItem().is(infernoHammer)
                    || p.getMainHandItem().is(sunSpear) || p.getMainHandItem().is(shadowDagger)
                    || p.getMainHandItem().is(dragonAxe) || p.getMainHandItem().is(bloodReaper) || p.getMainHandItem().is(earthBreaker)
                    || p.getItemBySlot(EquipmentSlot.LEGS).is(leggings) || p.getItemBySlot(EquipmentSlot.FEET).is(boots)) {
                String[] names = skills(p);
                String skill = names == null ? ""
                        : "  |  " + names[state(p).selected.getOrDefault(skillKey(p), 0) % names.length];
                p.displayClientMessage(Component.literal("Mana " + value + " / " + maxMana(p) + skill), true);
            }
        }

        State s = state(p);
        if (s.shields < 3 && System.currentTimeMillis() >= s.shieldsBackAt) s.shields = 3;
        if (!p.isAlive() || !s.shieldsOn || !wears(p, EquipmentSlot.CHEST, chestplate)) {
            s.hide();
            return;
        }
        ServerLevel level = p.level();
        if (s.displays.stream().anyMatch(d -> d.isRemoved() || d.level() != level)) s.hide();
        while (s.displays.size() > s.shields) s.displays.remove(s.displays.size() - 1).discard();
        while (s.displays.size() < s.shields) {
            Entity display = EntityType.ITEM_DISPLAY.create(level, EntitySpawnReason.TRIGGERED);
            if (display == null) return;
            display.getSlot(0).set(new ItemStack(Items.SHIELD));
            display.setPos(p.getX(), p.getY() + 1, p.getZ());
            level.addFreshEntity(display);
            s.displays.add(display);
        }
        for (int i = 0; i < s.displays.size(); i++) {
            double a = ticks * 0.12 + i * 2 * Math.PI / s.displays.size();
            Entity display = s.displays.get(i);
            display.setPos(p.getX() + Math.cos(a) * 1.2, p.getY() + 1, p.getZ() + Math.sin(a) * 1.2);
            display.setYRot((float) Math.toDegrees(a) - 90);
        }
    }

    private boolean ready(ServerPlayer p, State s, int ability, int seconds) {
        long now = System.currentTimeMillis();
        if (now < s.readyAt[ability]) {
            p.displayClientMessage(Component.literal("Cooldown: " + ((s.readyAt[ability] - now) / 1000 + 1) + "s"), true);
            return false;
        }
        s.readyAt[ability] = now + seconds * 1000L;
        return true;
    }

    private void use(ServerPlayer p, int ability) {
        if (!p.isAlive() || p.isSpectator()) return;
        State s = state(p);
        ServerLevel level = p.level();

        if (ability == 8) {
            endHole(p, s);
            return;
        }
        if (nullified(p)) {
            p.displayClientMessage(Component.literal("Abilities nullified!"), true);
            return;
        }
        if (ability == 7 && !p.getMainHandItem().is(voidSword)) {
            thirdSkill(p, s);
            return;
        }
        if (ability >= 5) {
            if (p.getMainHandItem().is(voidSword)) useVoid(p, s, ability);
            else if (p.getMainHandItem().is(soulSword)) useSoul(p, s, ability);
            else if (p.getMainHandItem().is(stormKatana)) useKatana(p, s, ability);
            else if (p.getMainHandItem().is(frostScythe)) useFrost(p, s, ability);
            else if (p.getMainHandItem().is(infernoHammer)) useInferno(p, s, ability);
            else if (p.getMainHandItem().is(bloodReaper)) useBlood(p, s, ability);
            else if (p.getMainHandItem().is(earthBreaker)) useEarth(p, s, ability);
            else if (p.getMainHandItem().is(sunSpear)) useSun(p, s, ability);
            else if (p.getMainHandItem().is(shadowDagger)) useDagger(p, s, ability);
            else if (p.getMainHandItem().is(dragonAxe)) useDragon(p, s, ability);
            return;
        }

        if (ability == 0 && wears(p, EquipmentSlot.HEAD, helmet) && ready(p, s, 0, 60)) {
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4;
                PrimedTnt tnt = new PrimedTnt(level, p.getX() + Math.cos(a) * 4, p.getY() + 0.5,
                        p.getZ() + Math.sin(a) * 4, p);
                tnt.setFuse(30);
                level.addFreshEntity(tnt);
            }
        } else if (ability == 1 && wears(p, EquipmentSlot.HEAD, helmet) && ready(p, s, 1, 60)) {
            Vec3 look = p.getLookAngle();
            for (int i = 0; i < 20; i++) {
                Vec3 spread = new Vec3(p.getRandom().nextDouble() - 0.5, p.getRandom().nextDouble() - 0.5,
                        p.getRandom().nextDouble() - 0.5).scale(0.25);
                shoot(p, EntityType.WIND_CHARGE, p.getEyePosition().add(look), look.scale(1.4).add(spread));
            }
        } else if (ability == 2 && wears(p, EquipmentSlot.CHEST, chestplate)) {
            s.shieldsOn = !s.shieldsOn;
            p.displayClientMessage(Component.literal(s.shieldsOn ? "Shields ON" : "Shields OFF"), true);
        } else if (ability == 3 && wears(p, EquipmentSlot.LEGS, leggings) && ready(p, s, 3, 50)) {
            push(p, 5);
            Vec3 look = p.getLookAngle();
            p.setDeltaMovement(look.x * 0.5, 1.0, look.z * 0.5);
            p.hurtMarked = true;
            s.noFall = true;
        } else if (ability == 4 && wears(p, EquipmentSlot.FEET, boots) && ready(p, s, 4, 60)) {
            push(p, 8);
            sound(p, SoundEvents.GENERIC_EXPLODE.value());
            for (int i = 0; i < 8; i++) {
                Vec3 sky = new Vec3(p.getX() + p.getRandom().nextDouble() * 16 - 8, p.getY() + 25 + i * 2,
                        p.getZ() + p.getRandom().nextDouble() * 16 - 8);
                shoot(p, EntityType.FIREBALL, sky, new Vec3(0, -1, 0));
            }
        }
    }

    private boolean fullSet(ServerPlayer p) {
        return wears(p, EquipmentSlot.HEAD, helmet) && wears(p, EquipmentSlot.CHEST, chestplate)
                && wears(p, EquipmentSlot.LEGS, leggings) && wears(p, EquipmentSlot.FEET, boots);
    }

    // يتأكد من المانا قبل ما يبدا الكولداون
    private boolean cast(ServerPlayer p, State s, int slot, int cost, int seconds) {
        if (mana(p) < cost) return pay(p, cost);
        return ready(p, s, slot, seconds) && pay(p, cost);
    }

    // ---------------- Soul Sword ----------------

    private void useSoul(ServerPlayer p, State s, int ability) {
        ServerLevel level = p.level();
        if (ability == 5 && cast(p, s, 8, 30, 30)) {
            for (LivingEntity other : level.getEntitiesOfClass(LivingEntity.class,
                    p.getBoundingBox().inflate(6), e -> e != p)) {
                if (other.hurtServer(level, level.damageSources().indirectMagic(p, p), 8f)) p.heal(2f);
                level.sendParticles(ParticleTypes.SOUL, other.getX(), other.getY() + 1, other.getZ(),
                        20, 0.3, 0.6, 0.3, 0.05);
            }
            sound(p, SoundEvents.BEACON_DEACTIVATE);
        } else if (ability == 6 && cast(p, s, 9, 25, 45)) {
            p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 300, 3));
            p.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 300, 1));
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, p.getX(), p.getY() + 1, p.getZ(),
                    80, 0.5, 1, 0.5, 0.05);
        }
    }

    // ---------------- Storm Katana ----------------

    private void useKatana(ServerPlayer p, State s, int ability) {
        ServerLevel level = p.level();
        if (ability == 5) {
            Entity target = lookingAt(p, 30);
            if (target == null || !cast(p, s, 10, 20, 10)) return;
            for (LivingEntity other : level.getEntitiesOfClass(LivingEntity.class,
                    target.getBoundingBox().inflate(4), e -> e != p)) {
                Entity bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
                if (bolt instanceof LightningBolt lightning) {
                    lightning.setVisualOnly(true);
                    lightning.setPos(other.getX(), other.getY(), other.getZ());
                    level.addFreshEntity(lightning);
                }
                other.hurtServer(level, level.damageSources().indirectMagic(p, p), 14f);
            }
        } else if (ability == 6 && cast(p, s, 11, 10, 5)) {
            Vec3 look = p.getLookAngle();
            p.setDeltaMovement(look.x * 2.2, look.y * 0.8 + 0.3, look.z * 2.2);
            p.hurtMarked = true;
            s.noFall = true;
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getY() + 1, p.getZ(),
                    60, 0.5, 0.5, 0.5, 0.2);
            sound(p, SoundEvents.ENDERMAN_TELEPORT);
        }
    }

    private static ItemLore lore(String... lines) {
        return new ItemLore(Arrays.stream(lines).map(l -> (Component) Component.literal(l)).toList());
    }

    private static Item weapon(String name, String first, String second) {
        return register(name, p -> new Item(p.sword(ToolMaterial.NETHERITE, 4.0f, -2.8f).fireResistant()
                .component(DataComponents.LORE, lore(first, second))));
    }

    private List<LivingEntity> around(ServerPlayer p, double r) {
        return p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(r), e -> e != p);
    }

    // ---------------- Frost Scythe ----------------

    private void useFrost(ServerPlayer p, State s, int ability) {
        ServerLevel level = p.level();
        if (ability == 5 && cast(p, s, 12, 30, 25)) {
            for (LivingEntity e : around(p, 7)) {
                e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 120, 4));
                e.setTicksFrozen(400);
                e.hurtServer(level, level.damageSources().indirectMagic(p, p), 6f);
            }
            level.sendParticles(ParticleTypes.SNOWFLAKE, p.getX(), p.getY() + 1, p.getZ(), 300, 4, 1, 4, 0.02);
        } else if (ability == 6 && mana(p) >= 15) {
            Entity target = lookingAt(p, 30);
            if (!(target instanceof LivingEntity e) || !cast(p, s, 13, 15, 8)) return;
            e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 80, 6));
            e.hurtServer(level, level.damageSources().indirectMagic(p, p), 12f);
            level.sendParticles(ParticleTypes.SNOWFLAKE, e.getX(), e.getY() + 1, e.getZ(), 80, 0.3, 0.8, 0.3, 0.05);
        }
    }

    // ---------------- Inferno Hammer ----------------

    private void useInferno(ServerPlayer p, State s, int ability) {
        ServerLevel level = p.level();
        if (ability == 5 && cast(p, s, 14, 35, 30)) {
            for (LivingEntity e : around(p, 6)) {
                e.igniteForSeconds(6);
                e.hurtServer(level, level.damageSources().indirectMagic(p, p), 10f);
            }
            push(p, 6);
            level.sendParticles(ParticleTypes.FLAME, p.getX(), p.getY() + 0.2, p.getZ(), 400, 3, 0.2, 3, 0.05);
            sound(p, SoundEvents.GENERIC_EXPLODE.value());
        } else if (ability == 6 && cast(p, s, 15, 20, 10)) {
            Vec3 look = p.getLookAngle();
            for (int i = -2; i <= 2; i++) {
                Vec3 dir = look.yRot(i * 0.12f);
                shoot(p, EntityType.SMALL_FIREBALL, p.getEyePosition().add(dir), dir);
            }
        }
    }

    private boolean shadowSet(ServerPlayer p) {
        return wears(p, EquipmentSlot.HEAD, shadowArmor.get(0)) && wears(p, EquipmentSlot.CHEST, shadowArmor.get(1))
                && wears(p, EquipmentSlot.LEGS, shadowArmor.get(2)) && wears(p, EquipmentSlot.FEET, shadowArmor.get(3));
    }

    private void armorSet(String name, ArmorMaterial material, List<Item> into) {
        for (ArmorType type : new ArmorType[]{ArmorType.HELMET, ArmorType.CHESTPLATE, ArmorType.LEGGINGS, ArmorType.BOOTS}) {
            into.add(register(name + "_" + type.getName(),
                    p -> new Item(p.humanoidArmor(material, type).fireResistant())));
        }
    }

    private boolean wearsSet(ServerPlayer p, List<Item> set) {
        return wears(p, EquipmentSlot.HEAD, set.get(0)) && wears(p, EquipmentSlot.CHEST, set.get(1))
                && wears(p, EquipmentSlot.LEGS, set.get(2)) && wears(p, EquipmentSlot.FEET, set.get(3));
    }

    private void buff(ServerPlayer p, net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect, int level) {
        p.addEffect(new MobEffectInstance(effect, 40, level, false, false));
    }

    private void setBonus(ServerPlayer p) {
        ServerLevel level = p.level();
        if (wearsSet(p, frostArmor)) {
            // يبطئ الوحوش القريبة
            for (LivingEntity e : around(p, 5)) {
                if (e instanceof Enemy) e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 2));
            }
            level.sendParticles(ParticleTypes.SNOWFLAKE, p.getX(), p.getY() + 1, p.getZ(), 12, 1.5, 0.5, 1.5, 0);
        } else if (wearsSet(p, stormArmor)) {
            buff(p, MobEffects.SPEED, 2);
            buff(p, MobEffects.JUMP_BOOST, 1);
            for (LivingEntity e : around(p, 6)) {
                if (e instanceof Enemy) {
                    e.hurtServer(level, level.damageSources().indirectMagic(p, p), 3f);
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK, e.getX(), e.getY() + 1, e.getZ(),
                            25, 0.3, 0.6, 0.3, 0.2);
                    break;
                }
            }
        } else if (wearsSet(p, celestialArmor)) {
            buff(p, MobEffects.REGENERATION, 1);
            buff(p, MobEffects.STRENGTH, 1);
            buff(p, MobEffects.FIRE_RESISTANCE, 0);
            if (p.isShiftKeyDown()) buff(p, MobEffects.SLOW_FALLING, 0);
            level.sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + 2.3, p.getZ(), 6, 0.4, 0.05, 0.4, 0);
        }
    }

    // كل زعيم يطيح 3 حاجات عشوائية من القائمة تاعو
    private void dropLoot(ServerLevel level, Entity boss, int kind) {
        List<Item> pool = switch (kind) {
            case 1 -> List.of(frostScythe, frostArmor.get(0), frostArmor.get(1), charm, Items.DIAMOND_BLOCK);
            case 2 -> List.of(infernoHammer, chestplate, leggings, Items.NETHERITE_INGOT, Items.ENCHANTED_GOLDEN_APPLE);
            case 3 -> List.of(stormKatana, stormArmor.get(0), stormArmor.get(1), stormArmor.get(3), Items.TOTEM_OF_UNDYING);
            case 4 -> List.of(voidSword, celestialArmor.get(0), celestialArmor.get(1), celestialArmor.get(2), celestialArmor.get(3));
            case 5 -> List.of(bloodReaper, shadowArmor.get(0), shadowArmor.get(1), shadowArmor.get(2), shadowArmor.get(3));
            case 6 -> List.of(earthBreaker, leggings, boots, Items.ANCIENT_DEBRIS, Items.ENCHANTED_GOLDEN_APPLE);
            default -> List.of(bloodReaper, soulSword, earthBreaker, charm, Items.NETHERITE_INGOT);
        };
        for (int i = 0; i < 3; i++) {
            boss.spawnAtLocation(level, new ItemStack(pool.get(level.getRandom().nextInt(pool.size()))));
        }
        boss.spawnAtLocation(level, new ItemStack(mythCore));
        boss.spawnAtLocation(level, new ItemStack(shadowShard, 4));
        boss.spawnAtLocation(level, new ItemStack(manaEye, 3));
    }

    private void bossAbility(ServerLevel level, Mob boss, int kind, boolean rage) {
        if (boss instanceof MythGuardian g) g.triggerAnim("attack", "slam");
        animate(level, boss.position(), switch (kind) {
            case 1 -> ParticleTypes.SNOWFLAKE;
            case 2 -> ParticleTypes.FLAME;
            case 3 -> ParticleTypes.ELECTRIC_SPARK;
            case 4 -> ParticleTypes.REVERSE_PORTAL;
            case 5 -> ParticleTypes.DAMAGE_INDICATOR;
            case 6 -> ParticleTypes.EXPLOSION;
            default -> ParticleTypes.SOUL_FIRE_FLAME;
        });
        if (kind == 2) {
            // حلقة كرات نار
            for (int i = 0; i < (rage ? 16 : 8); i++) {
                double a = i * Math.PI * 2 / (rage ? 16 : 8);
                Vec3 dir = new Vec3(Math.cos(a), 0, Math.sin(a));
                Entity ball = EntityType.SMALL_FIREBALL.create(level, EntitySpawnReason.TRIGGERED);
                if (ball == null) continue;
                Vec3 from = boss.position().add(dir.scale(2)).add(0, 1.5, 0);
                ball.setPos(from.x, from.y, from.z);
                ball.setDeltaMovement(dir.scale(0.8));
                if (ball instanceof Projectile projectile) projectile.setOwner(boss);
                level.addFreshEntity(ball);
            }
        }
        for (ServerPlayer p : level.players()) {
            if (p.isCreative() || p.isSpectator() || p.distanceToSqr(boss) > 144) continue;
            float damage = rage ? 14f : 9f;
            if (kind == 1) {
                p.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 80, 3));
                p.setTicksFrozen(300);
            } else if (kind == 3) {
                Entity bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
                if (bolt instanceof LightningBolt lightning) {
                    lightning.setVisualOnly(true);
                    lightning.setPos(p.getX(), p.getY(), p.getZ());
                    level.addFreshEntity(lightning);
                }
            } else if (kind == 4) {
                boss.teleportTo(p.getX() - p.getLookAngle().x * 3, p.getY(), p.getZ() - p.getLookAngle().z * 3);
                p.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 30, 2));
                p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 80, 0));
            }
            p.hurtServer(level, level.damageSources().mobAttack(boss), damage);
            if (kind == 5) {
                // الحاصد يشفي روحو من دمك
                boss.heal(rage ? 40f : 25f);
                p.addEffect(new MobEffectInstance(MobEffects.WITHER, 100, 1));
            }
            if (kind == 6) {
                Vec3 away = p.position().subtract(boss.position()).multiply(1, 0, 1).normalize().scale(1.5);
                p.setDeltaMovement(away.x, 1.2, away.z);
                p.hurtMarked = true;
            }
            if (kind == 0) {
                p.setDeltaMovement(p.getDeltaMovement().x, 1.0, p.getDeltaMovement().z);
                p.hurtMarked = true;
            }
        }
    }

    private void blast(ServerPlayer p, Vec3 center, double radius, float damage, ParticleOptions particle,
                       Consumer<LivingEntity> extra) {
        ServerLevel level = p.level();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class,
                new net.minecraft.world.phys.AABB(center, center).inflate(radius), e -> e != p)) {
            e.hurtServer(level, level.damageSources().indirectMagic(p, p), damage);
            extra.accept(e);
        }
        level.sendParticles(particle, center.x, center.y + 1, center.z, 200, radius / 2, 0.5, radius / 2, 0.05);
    }

    private static void effect(LivingEntity e, net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> type,
                               int duration, int amplifier) {
        e.addEffect(new MobEffectInstance(type, duration, amplifier));
    }

    private void dash(ServerPlayer p, State s, double forward, double up) {
        Vec3 look = p.getLookAngle();
        p.setDeltaMovement(look.x * forward, up, look.z * forward);
        p.hurtMarked = true;
        s.noFall = true;
    }

    private Vec3 aim(ServerPlayer p) {
        Entity target = lookingAt(p, 30);
        return target != null ? target.position() : p.position().add(p.getLookAngle().scale(8));
    }

    private void useSun(ServerPlayer p, State s, int ability) {
        if (ability == 5 && cast(p, s, 20, 30, 20)) {
            blast(p, p.position(), 7, 9f, ParticleTypes.END_ROD, e -> effect(e, MobEffects.BLINDNESS, 80, 0));
        } else if (ability == 6 && cast(p, s, 21, 15, 8)) {
            dash(p, s, 2.0, 0.4);
        }
    }

    private void useDagger(ServerPlayer p, State s, int ability) {
        if (ability == 5) {
            Entity target = lookingAt(p, 16);
            if (!(target instanceof LivingEntity e) || !cast(p, s, 22, 20, 10)) return;
            Vec3 behind = e.position().subtract(e.getLookAngle().multiply(1.5, 0, 1.5));
            p.teleportTo(behind.x, behind.y, behind.z);
            e.hurtServer(p.level(), p.level().damageSources().indirectMagic(p, p), 18f);
        } else if (ability == 6 && cast(p, s, 23, 25, 30)) {
            effect(p, MobEffects.INVISIBILITY, 160, 0);
            effect(p, MobEffects.SPEED, 160, 2);
        }
    }

    private void useDragon(ServerPlayer p, State s, int ability) {
        if (ability == 5 && cast(p, s, 24, 30, 18)) {
            Vec3 look = p.getLookAngle();
            for (int i = 3; i <= 9; i += 3) {
                blast(p, p.position().add(look.scale(i)), 2, 6f, ParticleTypes.FLAME, e -> e.igniteForSeconds(5));
            }
        } else if (ability == 6 && cast(p, s, 25, 20, 12)) {
            push(p, 5);
            dash(p, s, 1.0, 1.4);
        }
    }

    // القدرة الثالثة (زر B) لكل سلاح ما عدا سيف الفراغ
    private void thirdSkill(ServerPlayer p, State s) {
        ItemStack held = p.getMainHandItem();
        if (held.is(soulSword) && cast(p, s, 30, 50, 60)) {
            blast(p, p.position(), 9, 12f, ParticleTypes.SOUL, e -> effect(e, MobEffects.WITHER, 100, 1));
        } else if (held.is(stormKatana) && cast(p, s, 31, 50, 45)) {
            blast(p, p.position(), 10, 12f, ParticleTypes.ELECTRIC_SPARK, e -> effect(e, MobEffects.SLOWNESS, 60, 3));
        } else if (held.is(frostScythe) && cast(p, s, 32, 45, 45)) {
            blast(p, aim(p), 6, 14f, ParticleTypes.SNOWFLAKE, e -> e.setTicksFrozen(500));
        } else if (held.is(infernoHammer) && cast(p, s, 33, 50, 45)) {
            blast(p, aim(p), 6, 16f, ParticleTypes.LAVA, e -> e.igniteForSeconds(8));
        } else if (held.is(bloodReaper) && cast(p, s, 34, 45, 45)) {
            blast(p, p.position(), 8, 10f, ParticleTypes.DAMAGE_INDICATOR, e -> p.heal(4f));
        } else if (held.is(earthBreaker) && cast(p, s, 35, 40, 40)) {
            effect(p, MobEffects.ABSORPTION, 300, 4);
            blast(p, p.position(), 5, 8f, ParticleTypes.EXPLOSION, e -> effect(e, MobEffects.SLOWNESS, 100, 4));
        } else if (held.is(sunSpear) && cast(p, s, 36, 60, 60)) {
            blast(p, aim(p), 6, 22f, ParticleTypes.FLAME, e -> effect(e, MobEffects.GLOWING, 200, 0));
        } else if (held.is(shadowDagger) && cast(p, s, 37, 35, 30)) {
            blast(p, aim(p), 4, 4f, ParticleTypes.WITCH, e -> effect(e, MobEffects.POISON, 160, 2));
        } else if (held.is(dragonAxe) && cast(p, s, 38, 45, 45)) {
            effect(p, MobEffects.STRENGTH, 200, 2);
            blast(p, p.position(), 8, 5f, ParticleTypes.FLAME,
                    e -> effect(e, MobEffects.WEAKNESS, 160, 1));
        }
    }

    // ---------------- Blood Reaper ----------------

    private void useBlood(ServerPlayer p, State s, int ability) {
        ServerLevel level = p.level();
        if (ability == 5 && cast(p, s, 16, 35, 30)) {
            for (LivingEntity e : around(p, 6)) {
                if (e.hurtServer(level, level.damageSources().indirectMagic(p, p), 9f)) p.heal(3f);
            }
        } else if (ability == 6 && cast(p, s, 17, 25, 45)) {
            p.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 200, 1));
            p.addEffect(new MobEffectInstance(MobEffects.SPEED, 200, 1));
        }
    }

    // ---------------- Earth Breaker ----------------

    private void useEarth(ServerPlayer p, State s, int ability) {
        ServerLevel level = p.level();
        if (ability == 5 && cast(p, s, 18, 30, 25)) {
            for (LivingEntity e : around(p, 7)) {
                e.hurtServer(level, level.damageSources().indirectMagic(p, p), 10f);
                e.setDeltaMovement(e.getDeltaMovement().x, 1.1, e.getDeltaMovement().z);
                e.hurtMarked = true;
            }
            sound(p, SoundEvents.GENERIC_EXPLODE.value());
        } else if (ability == 6 && cast(p, s, 19, 15, 8)) {
            Vec3 look = p.getLookAngle();
            p.setDeltaMovement(look.x * 1.4, 1.2, look.z * 1.4);
            p.hurtMarked = true;
            s.noFall = true;
        }
    }

    // ---------------- Items & Boss ----------------

    private final class Charm extends Item {
        Charm(Item.Properties properties) {
            super(properties);
        }

        @Override
        public InteractionResult use(Level level, Player user, InteractionHand hand) {
            if (user instanceof ServerPlayer player) {
                player.setHealth(player.getMaxHealth());
                player.clearFire();
                player.setAttached(MANA, maxMana(player));
                player.getCooldowns().addCooldown(player.getItemInHand(hand), 2400);
            }
            return InteractionResult.SUCCESS;
        }
    }

    private final class Sigil extends Item {
        private final int kind;

        Sigil(int kind, Item.Properties properties) {
            super(properties);
            this.kind = kind;
        }

        @Override
        public InteractionResult use(Level level, Player user, InteractionHand hand) {
            if (user instanceof ServerPlayer player) {
                if (!bosses.isEmpty()) {
                    player.displayClientMessage(Component.literal("A Guardian is already awake"), true);
                } else if (summon(player, kind)) {
                    player.getItemInHand(hand).shrink(1);
                }
            }
            return InteractionResult.SUCCESS;
        }
    }

    private boolean summon(ServerPlayer p, int kind) {
        ServerLevel level = p.level();
        Entity entity = BOSS_TYPES.get(kind).create(level, EntitySpawnReason.TRIGGERED);
        if (!(entity instanceof MythGuardian boss)) return false;
        boss.setPos(p.getX() + 4, p.getY(), p.getZ());
        boss.getAttribute(Attributes.MAX_HEALTH).setBaseValue(BOSS_HEALTH[kind]);
        boss.getAttribute(Attributes.SCALE).setBaseValue(1.6);
        boss.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.3);
        boss.setHealth(BOSS_HEALTH[kind]);
        boss.setCustomName(Component.literal(BOSS_NAMES[kind]));
        boss.setAttached(BOSS_KIND, kind);
        boss.setPersistenceRequired();
        boss.setAttached(BOSS, true);
        boss.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(8 + kind * 2);
        level.addFreshEntity(boss);
        boss.setTarget(p);
        boss.triggerAnim("attack", "spawn");
        animate(level, boss.position(), ParticleTypes.END_ROD);
        track(boss);
        sound(p, SoundEvents.BEACON_DEACTIVATE);
        return true;
    }

    private void track(Mob boss) {
        bosses.computeIfAbsent(boss, b -> new ServerBossEvent(
                Component.literal(BOSS_NAMES[b.getAttachedOrElse(BOSS_KIND, 0)]),
                switch (b.getAttachedOrElse(BOSS_KIND, 0)) {
                    case 1 -> BossEvent.BossBarColor.BLUE;
                    case 2 -> BossEvent.BossBarColor.RED;
                    default -> BossEvent.BossBarColor.PURPLE;
                }, BossEvent.BossBarOverlay.NOTCHED_10));
    }

    private void tickBosses() {
        bosses.entrySet().removeIf(entry -> {
            Mob boss = entry.getKey();
            ServerBossEvent bar = entry.getValue();
            if (boss.isRemoved() || !boss.isAlive() || !(boss.level() instanceof ServerLevel level)) {
                bar.removeAllPlayers();
                return true;
            }
            bar.setProgress(boss.getHealth() / boss.getMaxHealth());
            bar.removeAllPlayers();
            for (ServerPlayer p : level.players()) {
                if (p.distanceToSqr(boss) < 64 * 64) bar.addPlayer(p);
            }
            // كل 8 ثواني ضربة أرضية، وتقوى تحت نص الدم
            boolean rage = boss.getHealth() < boss.getMaxHealth() / 2;
            if (ticks % (rage ? 100 : 160) == 0) {
                bossAbility(level, boss, boss.getAttachedOrElse(BOSS_KIND, 0), rage);
            }
            return false;
        });
    }

    // ---------------- Animations ----------------

    // ---------------- F5 / Alt ----------------

    private String[] skills(ServerPlayer p) {
        ItemStack held = p.getMainHandItem();
        if (held.is(voidSword)) return new String[]{"Nullify", "Void Swap", "Black Hole"};
        if (held.is(soulSword)) {
            return swords.beastMode(p)
                    ? new String[]{"Rabbit Army", "Storm Bird", "Fire & Ice Wolves", "Living Armor", "Magma Titan"}
                    : new String[]{"Homing Soul", "Soul Warriors"};
        }
        if (held.is(stormKatana)) {
            return swords.lightningMode(p)
                    ? new String[]{"Storm Golem", "Domain"}
                    : new String[]{"Nature Spirits", "Roots", "Healing Hands"};
        }
        return null;
    }

    private String skillKey(ServerPlayer p) {
        ItemStack held = p.getMainHandItem();
        if (held.is(voidSword)) return "void";
        if (held.is(soulSword)) return swords.beastMode(p) ? "beast" : "soul";
        return swords.lightningMode(p) ? "lightning" : "nature";
    }

    private void swordInput(ServerPlayer p, State s, int input) {
        if (input == 12) { // طلقت Alt
            endHole(p, s);
            return;
        }
        String[] names = skills(p);
        if (names == null) return;
        String key = skillKey(p);
        int selected = s.selected.getOrDefault(key, 0) % names.length;
        if (input == 10) { // F5
            selected = (selected + 1) % names.length;
            s.selected.put(key, selected);
            if (key.equals("beast")) swords.selectBeast(p, selected);
            else p.displayClientMessage(Component.literal("Skill: " + names[selected]), true);
            return;
        }
        s.used = true;
        if (mana(p) == 0 || nullified(p)) {
            p.displayClientMessage(Component.literal("Abilities blocked"), true);
            return;
        }
        switch (key) {
            case "void" -> useVoid(p, s, 5 + selected);
            case "soul" -> swords.soulUse(p, selected == 1);
            case "beast" -> {
                swords.selectBeast(p, selected);
                swords.soulUse(p, false);
            }
            default -> swords.katanaSkill(p, selected);
        }
    }

    // Shift لمدة 5 ثواني = تبدل الطور
    private void gestures(ServerPlayer p) {
        State s = state(p);
        long now = System.currentTimeMillis();
        boolean down = p.isShiftKeyDown() && !p.isPassenger();
        if (down && !s.sneaking) {
            s.sneakStart = now;
            s.used = false;
            s.held = false;
        } else if (down && !s.used && !s.held && now - s.sneakStart >= 5000) {
            s.held = true;
            if (mana(p) > 0 && !nullified(p)) swords.hold(p);
        }
        s.sneaking = down;
    }

    // يشغل الأنيميشن غير إذا القدرة خدمت فعلا (تبدل الكولداون ولا المانا)
    private void activate(ServerPlayer p, int ability) {
        State s = state(p);
        if (ability >= 10) {
            if (p.isAlive() && !p.isSpectator()) swordInput(p, s, ability);
            return;
        }
        long before = Arrays.stream(s.readyAt).sum();
        int manaBefore = mana(p);
        use(p, ability);
        if (before == Arrays.stream(s.readyAt).sum() && manaBefore == mana(p)) return;
        p.swing(InteractionHand.MAIN_HAND, true);
        ItemStack held = p.getMainHandItem();
        ParticleOptions main = ParticleTypes.END_ROD;
        if (ability == 0 || ability == 4) main = ParticleTypes.FLAME;
        else if (ability == 1 || ability == 3) main = ParticleTypes.CLOUD;
        else if (held.is(voidSword)) main = ParticleTypes.REVERSE_PORTAL;
        else if (held.is(soulSword)) main = ParticleTypes.SOUL_FIRE_FLAME;
        else if (held.is(stormKatana)) main = ParticleTypes.ELECTRIC_SPARK;
        else if (held.is(frostScythe)) main = ParticleTypes.SNOWFLAKE;
        else if (held.is(infernoHammer)) main = ParticleTypes.FLAME;
        else if (held.is(bloodReaper)) main = ParticleTypes.DAMAGE_INDICATOR;
        else if (held.is(earthBreaker)) main = ParticleTypes.EXPLOSION;
        if (held.is(sunSpear)) main = ParticleTypes.END_ROD;
        else if (held.is(shadowDagger)) main = ParticleTypes.WITCH;
        else if (held.is(dragonAxe)) main = ParticleTypes.FLAME;
        animate(p.level(), p.position(), main);
    }

    // موجة تكبر على الأرض + حلزون يطلع حول اللاعب
    private void animate(ServerLevel level, Vec3 c, ParticleOptions type) {
        long start = ticks;
        animations.add(now -> {
            int age = (int) (now - start);
            double radius = 0.5 + age * 0.45;
            for (int i = 0; i < 36; i++) {
                double a = i * Math.PI / 18;
                level.sendParticles(type, c.x + Math.cos(a) * radius, c.y + 0.15, c.z + Math.sin(a) * radius,
                        1, 0, 0, 0, 0);
            }
            for (int i = 0; i < 3; i++) {
                double a = age * 0.55 + i * 2 * Math.PI / 3;
                level.sendParticles(type, c.x + Math.cos(a), c.y + age * 0.16, c.z + Math.sin(a),
                        3, 0.05, 0.05, 0.05, 0);
            }
            return age < 16;
        });
    }

    // ---------------- Void Sword ----------------

    boolean nullified(ServerPlayer target) {
        long now = System.currentTimeMillis();
        for (ServerPlayer other : target.level().players()) {
            if (other != target && state(other).nullUntil > now && other.distanceToSqr(target) <= 25) return true;
        }
        return false;
    }

    boolean pay(ServerPlayer p, int cost) {
        if (mana(p) < cost) {
            p.displayClientMessage(Component.literal("Not enough mana (" + cost + ")"), true);
            return false;
        }
        p.setAttached(MANA, mana(p) - cost);
        return true;
    }

    private void useVoid(ServerPlayer p, State s, int ability) {
        if (ability == 5 && mana(p) >= 10 && ready(p, s, 5, 60)) {
            pay(p, 10);
            s.nullUntil = System.currentTimeMillis() + 30_000L;
            sound(p, SoundEvents.BEACON_DEACTIVATE);
        } else if (ability == 6) {
            Entity target = lookingAt(p, 30);
            if (target == null || !pay(p, 10)) return;
            Vec3 mine = p.position();
            Vec3 theirs = target.position();
            p.teleportTo(theirs.x, theirs.y, theirs.z);
            target.teleportTo(mine.x, mine.y, mine.z);
            sound(p, SoundEvents.ENDERMAN_TELEPORT);
        } else if (ability == 7 && s.hole == null && mana(p) >= 60 && ready(p, s, 7, 60)) {
            pay(p, 60);
            s.holeUntil = System.currentTimeMillis() + 10_000L;
            s.holeLevel = p.level();
            s.hole = p.getEyePosition().add(p.getLookAngle().scale(12));
        }
    }

    Entity lookingAt(ServerPlayer p, double range) {
        Vec3 from = p.getEyePosition();
        Vec3 to = from.add(p.getLookAngle().scale(range));
        Entity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Entity e : p.level().getEntities(p, p.getBoundingBox().inflate(range))) {
            if (e.getType() == EntityType.ITEM_DISPLAY) continue;
            var hit = e.getBoundingBox().inflate(0.3).clip(from, to);
            if (hit.isPresent() && from.distanceToSqr(hit.get()) < bestDistance) {
                best = e;
                bestDistance = from.distanceToSqr(hit.get());
            }
        }
        return best;
    }

    private void tickHole(ServerPlayer p, State s) {
        if (s.hole == null) return;
        if (!p.isAlive() || p.level() != s.holeLevel || nullified(p)) {
            s.hole = null;
            return;
        }
        if (System.currentTimeMillis() >= s.holeUntil) {
            endHole(p, s);
            return;
        }
        ServerLevel level = p.level();
        // يتبع وين تشوف
        Vec3 goal = p.getEyePosition().add(p.getLookAngle().scale(12));
        s.hole = s.hole.add(goal.subtract(s.hole).scale(0.25));
        Vec3 c = s.hole;
        level.sendParticles(ParticleTypes.SQUID_INK, c.x, c.y, c.z, 40, 0.8, 0.8, 0.8, 0.01);
        level.sendParticles(ParticleTypes.PORTAL, c.x, c.y, c.z, 60, 1.5, 1.5, 1.5, 0.5);
        for (Entity e : level.getEntities(p, p.getBoundingBox().move(c.subtract(p.position())).inflate(8))) {
            if (e.getType() == EntityType.ITEM_DISPLAY) continue;
            Vec3 pull = c.subtract(e.position());
            if (pull.length() > 8) continue;
            e.setDeltaMovement(e.getDeltaMovement().add(pull.normalize().scale(0.15)));
            e.hurtMarked = true;
            if (ticks % 10 == 0 && e instanceof LivingEntity living && pull.length() < 3) {
                living.hurtServer(level, level.damageSources().indirectMagic(p, p), 8f);
            }
        }
    }

    private void endHole(ServerPlayer p, State s) {
        if (s.hole == null) return;
        Vec3 c = s.hole;
        s.hole = null;
        s.holeLevel.explode(p, c.x, c.y, c.z, 6f, Level.ExplosionInteraction.TNT);
    }

    private void shoot(ServerPlayer owner, EntityType<?> type, Vec3 from, Vec3 velocity) {
        Entity entity = type.create(owner.level(), EntitySpawnReason.TRIGGERED);
        if (entity == null) return;
        entity.setPos(from.x, from.y, from.z);
        entity.setDeltaMovement(velocity);
        if (entity instanceof Projectile projectile) projectile.setOwner(owner);
        owner.level().addFreshEntity(entity);
    }

    private void push(ServerPlayer p, double radius) {
        for (LivingEntity other : p.level().getEntitiesOfClass(LivingEntity.class,
                p.getBoundingBox().inflate(radius, 3, radius), e -> e != p)) {
            Vec3 away = other.position().subtract(p.position()).multiply(1, 0, 1).normalize().scale(1.3);
            other.setDeltaMovement(away.x, 0.7, away.z);
            other.hurtMarked = true;
        }
    }
}
