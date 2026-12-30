package me.server.myth;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import com.mojang.serialization.Codec;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// سيف الأرواح وكاتانا الطبيعة والبرق
public class Swords {
    private static final String[] BEASTS = {"Rabbit Army", "Storm Bird", "Fire & Ice Wolves", "Living Armor", "Magma Titan"};
    private static final int[] BEAST_COST = {20, 50, 30, 30, 100};
    private static final long FIVE_MINUTES = 5 * 60 * 1000L;

    private static final AttachmentType<Integer> TAMED = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath("myth", "tamed"), b -> b.persistent(Codec.INT).copyOnDeath());

    private record Missile(Vec3[] pos, LivingEntity target, long until) {}
    private record Root(LivingEntity entity, Vec3 pos, long until) {}
    private record Prop(Entity display, long until) {}

    private static final class Data {
        int souls, beast;
        boolean beastMode, lightningMode;
        int wild = -1;
        Mob wildMob;
        int out = -1;
        final List<Mob> beasts = new ArrayList<>();
        final List<Mob> warriors = new ArrayList<>();
        final List<Mob> spirits = new ArrayList<>();
        final List<Mob> golems = new ArrayList<>();
        final List<Missile> missiles = new ArrayList<>();
        final List<Root> roots = new ArrayList<>();
        final List<Mob> hands = new ArrayList<>();
        long handsAt;
        double liftFrom;
        boolean lifted;
        final long[] deadUntil = new long[5];
        int rabbits = 20, golemStock = 2;
        long rabbitsBackAt, golemsBackAt, warriorsUntil, spiritsUntil, healUntil, lastHit, lastStrike, magmaAt;
        LivingEntity target, grabbed, strike;
        long grabbedAt;
        Domain domain;
        boolean domainInRain;
        final List<LivingEntity> trapped = new ArrayList<>();
        long domainUntil, domainReadyAt, domainOpenedAt;
    }

    // الشكل الخاص: الوحش مخفي، والموديل تاعنا يتبعو
    private record Skin(Entity display, int height, long born) {}
    private final Map<Mob, Skin> skins = new HashMap<>();
    private final List<Prop> props = new ArrayList<>();

    private final MythMod mod;
    private final Map<UUID, Data> all = new HashMap<>();

    Swords(MythMod mod) {
        this.mod = mod;
    }

    private Data data(ServerPlayer p) {
        return all.computeIfAbsent(p.getUUID(), k -> new Data());
    }

    private static void say(ServerPlayer p, String text) {
        p.displayClientMessage(Component.literal(text), true);
    }

    private static void particles(ServerLevel level, ParticleOptions type, Vec3 at, int count, double spread) {
        level.sendParticles(type, at.x, at.y, at.z, count, spread, spread, spread, 0.02);
    }

    private static void circle(ServerLevel level, ParticleOptions type, Vec3 c, double radius, int points) {
        for (int i = 0; i < points; i++) {
            double a = i * 2 * Math.PI / points;
            particles(level, type, c.add(Math.cos(a) * radius, 0.1, Math.sin(a) * radius), 1, 0);
        }
    }

    // ---------------- minions ----------------

    private Mob spawn(ServerPlayer p, EntityType<?> type, double health, double scale) {
        ServerLevel level = p.level();
        Entity entity = type.create(level, EntitySpawnReason.TRIGGERED);
        if (!(entity instanceof Mob mob)) return null;
        double a = p.getRandom().nextDouble() * Math.PI * 2;
        mob.setPos(p.getX() + Math.cos(a) * 2, p.getY() + 0.5, p.getZ() + Math.sin(a) * 2);
        AttributeInstance max = mob.getAttribute(Attributes.MAX_HEALTH);
        if (max != null) max.setBaseValue(health);
        AttributeInstance size = mob.getAttribute(Attributes.SCALE);
        if (size != null) size.setBaseValue(scale);
        mob.setHealth((float) health);
        mob.addTag("myth_minion");
        level.addFreshEntity(mob);
        return mob;
    }

    private static void remove(List<Mob> list) {
        list.forEach(Entity::discard);
        list.clear();
    }

    boolean isMinionOf(ServerPlayer p, Entity e) {
        Data d = data(p);
        return d.hands.contains(e) || d.beasts.contains(e) || d.warriors.contains(e) || d.spirits.contains(e) || d.golems.contains(e);
    }

    private LivingEntity findTarget(ServerPlayer p, Data d) {
        if (d.target != null && d.target.isAlive() && d.target.level() == p.level()
                && d.target.distanceToSqr(p) < 900 && !isMinionOf(p, d.target)) return d.target;
        LivingEntity best = null;
        for (LivingEntity e : p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(16),
                e -> e != p && e.isAlive() && (e instanceof Enemy || e instanceof ServerPlayer))) {
            if (isMinionOf(p, e) || (e instanceof ServerPlayer other && (other.isCreative() || other.isSpectator()))) continue;
            if (best == null || e.distanceToSqr(p) < best.distanceToSqr(p)) best = e;
        }
        return best;
    }

    private LivingEntity weakest(ServerPlayer p, Data d, LivingEntity fallback) {
        LivingEntity best = fallback;
        for (LivingEntity e : p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(20),
                e -> e != p && e.isAlive() && (e instanceof Enemy || e instanceof ServerPlayer))) {
            if (isMinionOf(p, e) || (e instanceof ServerPlayer other && (other.isCreative() || other.isSpectator()))) continue;
            if (best == null || e.getHealth() < best.getHealth()) best = e;
        }
        return best;
    }

    private void command(ServerPlayer p, List<Mob> list, LivingEntity target, float damage, long ticks) {
        list.removeIf(m -> !m.isAlive());
        for (Mob mob : new ArrayList<>(list)) {
            if (mob.level() != p.level()) {
                mob.discard();
                continue;
            }
            mob.clearFire();
            mob.setTarget(target);
            if (mob.distanceToSqr(p) > 400) mob.teleportTo(p.getX(), p.getY(), p.getZ());
            if (target == null) {
                if (ticks % 10 == 0 && mob.distanceToSqr(p) > 25) mob.getNavigation().moveTo(p, 1.3);
                continue;
            }
            if (ticks % 10 == 0) mob.getNavigation().moveTo(target, 1.4);
            double reach = mob.getBbWidth() / 2 + target.getBbWidth() / 2 + 1.5;
            if (ticks % 20 == 0 && mob.distanceToSqr(target) < reach * reach) {
                target.hurtServer(p.level(), p.level().damageSources().mobAttack(mob), damage);
            }
        }
    }

    private void strike(ServerPlayer p, ServerLevel level, Vec3 at, float damage) {
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
        if (bolt != null) {
            bolt.setPos(at.x, at.y, at.z);
            bolt.setVisualOnly(true);
            level.addFreshEntity(bolt);
        }
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class,
                p.getBoundingBox().move(at.subtract(p.position())).inflate(2), e -> e != p && !isMinionOf(p, e))) {
            e.hurtServer(level, level.damageSources().indirectMagic(p, p), damage);
        }
    }

    private void skin(Mob mob, String name) {
        if (mob == null) return;
        int height = switch (name) {
            case "rabbit" -> 18;
            case "bird" -> 19;
            case "wolf_fire", "wolf_ice" -> 24;
            case "wolf_merged" -> 31;
            case "armor" -> 36;
            case "spirit" -> 37;
            case "hand_right", "hand_left" -> 39;
            default -> 47;
        };
        ServerLevel level = (ServerLevel) mob.level();
        Entity display = EntityType.ITEM_DISPLAY.create(level, EntitySpawnReason.TRIGGERED);
        if (display == null) return;
        display.getSlot(0).set(new ItemStack(BuiltInRegistries.ITEM.getValue(
                Identifier.fromNamespaceAndPath("myth", "beast_" + name))));
        display.setPos(mob.getX(), mob.getY() - height / 32.0, mob.getZ()); // يبدا تحت الأرض
        display.addTag("myth_skin");
        level.addFreshEntity(display);
        // حركة ناعمة
        level.getServer().getCommands().performPrefixedCommand(
                level.getServer().createCommandSourceStack().withSuppressedOutput(),
                "data merge entity " + display.getStringUUID() + " {teleport_duration:2}");
        // يخرج من بركة ظل
        particles(level, ParticleTypes.SQUID_INK, mob.position().add(0, 0.2, 0), 40, 0.7);
        particles(level, ParticleTypes.LARGE_SMOKE, mob.position().add(0, 0.5, 0), 20, 0.5);
        mob.setInvisible(true);
        mob.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        skins.put(mob, new Skin(display, height, System.currentTimeMillis()));
    }

    // موديل ثابت (أغصان) يبقى مدة ويختفي
    private void prop(ServerLevel level, String name, Vec3 at, int height, long millis) {
        Entity display = EntityType.ITEM_DISPLAY.create(level, EntitySpawnReason.TRIGGERED);
        if (display == null) return;
        display.getSlot(0).set(new ItemStack(BuiltInRegistries.ITEM.getValue(
                Identifier.fromNamespaceAndPath("myth", "beast_" + name))));
        display.setPos(at.x, at.y + height / 32.0, at.z);
        display.setYRot(level.getRandom().nextFloat() * 360);
        display.addTag("myth_skin");
        level.addFreshEntity(display);
        particles(level, ParticleTypes.HAPPY_VILLAGER, at.add(0, 0.5, 0), 12, 0.5);
        props.add(new Prop(display, System.currentTimeMillis() + millis));
    }

    void tickSkins() {
        long time = System.currentTimeMillis();
        props.removeIf(prop -> {
            if (time < prop.until()) return false;
            prop.display().discard();
            return true;
        });
        skins.entrySet().removeIf(entry -> {
            Mob mob = entry.getKey();
            Skin skin = entry.getValue();
            if (!mob.isAlive() || mob.isRemoved()) {
                skin.display().discard();
                return true;
            }
            mob.setInvisible(true);
            mob.clearFire();
            if (mob.tickCount % 4 == 0) {
                particles((ServerLevel) mob.level(), ParticleTypes.SMOKE, mob.position().add(0, 0.2, 0), 3, 0.3);
            }
            // السحابة السوداء تطلع من الأرض، والوحش يخرج منها
            double rise = Math.min(1.0, (System.currentTimeMillis() - skin.born()) / 1500.0);
            if (rise < 1) {
                ServerLevel level = (ServerLevel) mob.level();
                double wide = 0.3 + mob.getBbWidth() / 2;
                level.sendParticles(ParticleTypes.LARGE_SMOKE, mob.getX(), mob.getY() + rise * mob.getBbHeight() / 2,
                        mob.getZ(), 25, wide, 0.2 + rise * mob.getBbHeight() / 4, wide, 0.01);
                level.sendParticles(ParticleTypes.SQUID_INK, mob.getX(), mob.getY() + 0.1, mob.getZ(),
                        12, wide, 0.1, wide, 0.01);
            }
            skin.display().setPos(mob.getX(), mob.getY() + skin.height() / 32.0 - (1 - rise) * skin.height() / 16.0,
                    mob.getZ());
            skin.display().setYRot(mob.yBodyRot);
            return false;
        });
    }

    // ---------------- soul sword ----------------

    void soulUse(ServerPlayer p, boolean sneaking) {
        Data d = data(p);
        if (d.beastMode) {
            summon(p, d);
            return;
        }
        long now = System.currentTimeMillis();
        if (sneaking) {
            if (d.souls < 5) say(p, "Souls " + d.souls + "/5");
            else if (mod.pay(p, 20)) {
                d.souls = 0;
                d.warriorsUntil = now + 20_000L;
                remove(d.warriors);
                for (int i = 0; i < 3; i++) add(d.warriors, spawn(p, EntityType.WITHER_SKELETON, 40, 1));
            }
            return;
        }
        Entity looked = mod.lookingAt(p, 30);
        LivingEntity target = looked instanceof LivingEntity living ? living : findTarget(p, d);
        if (d.souls == 0 || target == null) say(p, "Souls " + d.souls + "/5");
        else if (mod.pay(p, 5)) {
            d.souls--;
            d.missiles.add(new Missile(new Vec3[]{p.getEyePosition()}, target, now + 6000L));
        }
    }

    private static void add(List<Mob> list, Mob mob) {
        if (mob != null) list.add(mob);
    }

    boolean beastMode(ServerPlayer p) {
        return data(p).beastMode;
    }

    boolean lightningMode(ServerPlayer p) {
        return data(p).lightningMode;
    }

    void selectBeast(ServerPlayer p, int beast) {
        Data d = data(p);
        d.beast = beast;
        long left = (d.deadUntil[beast] - System.currentTimeMillis()) / 1000;
        boolean tamed = (p.getAttachedOrElse(TAMED, 0) & (1 << beast)) != 0;
        say(p, BEASTS[beast] + (left > 0 ? " (" + left + "s)" : tamed ? "" : " (wild)"));
    }

    private void dismiss(Data d) {
        if (d.out == 0) {
            d.beasts.removeIf(m -> !m.isAlive());
            d.rabbits = d.beasts.size();
            if (d.rabbits < 20 && d.rabbitsBackAt == 0) d.rabbitsBackAt = System.currentTimeMillis() + FIVE_MINUTES;
        }
        remove(d.beasts);
        d.out = -1;
    }

    private void summon(ServerPlayer p, Data d) {
        long now = System.currentTimeMillis();
        int beast = d.beast;
        // كليك يمين ثاني على الذياب = يندمجو
        if (beast == 2 && d.out == 2 && d.beasts.size() == 2) {
            remove(d.beasts);
            add(d.beasts, spawn(p, EntityType.WOLF, 200, 2.2));
            if (!d.beasts.isEmpty()) skin(d.beasts.get(0), "wolf_merged");
            particles(p.level(), ParticleTypes.EXPLOSION, p.position().add(0, 1, 0), 3, 1);
            return;
        }
        // وأنت راكب الطائر: رعد
        if (beast == 1 && d.beasts.contains(p.getVehicle())) {
            if (now - d.lastStrike > 3000 && mod.pay(p, 10)) {
                d.lastStrike = now;
                strike(p, p.level(), p.pick(60, 1f, false).getLocation(), 16f);
            }
            return;
        }
        if (beast == 1 && d.out == 1 && !d.beasts.isEmpty()) {
            p.startRiding(d.beasts.get(0));
            return;
        }
        if (d.out == beast && !d.beasts.isEmpty()) return;
        if (now < d.deadUntil[beast]) {
            say(p, "Cooldown: " + ((d.deadUntil[beast] - now) / 1000) + "s");
            return;
        }
        boolean tamed = (p.getAttachedOrElse(TAMED, 0) & (1 << beast)) != 0;
        if (!tamed) {
            if (d.wildMob != null && d.wildMob.isAlive()) {
                say(p, "Defeat the wild beast first");
                return;
            }
            EntityType<?>[] wild = {EntityType.RABBIT, EntityType.PHANTOM, EntityType.WOLF, EntityType.IRON_GOLEM, EntityType.IRON_GOLEM};
            double[] health = {30, 60, 60, 80, 150};
            double[] scale = {1.8, 3.5, 1.4, 0.8, 1.1};
            d.wild = beast;
            d.wildMob = spawn(p, wild[beast], health[beast], scale[beast]);
            if (d.wildMob != null) d.wildMob.setTarget(p);
            skin(d.wildMob, new String[]{"rabbit", "bird", "wolf_ice", "armor", "magma"}[beast]);
            say(p, "Kill it to tame it!");
            return;
        }
        if (beast == 0 && d.rabbits == 0) {
            say(p, "Rabbits are recovering");
            return;
        }
        if (!mod.pay(p, BEAST_COST[beast])) return;
        dismiss(d);
        d.out = beast;
        if (beast == 0) for (int i = 0; i < d.rabbits; i++) add(d.beasts, spawn(p, EntityType.RABBIT, 6, 1));
        if (beast == 1) {
            Mob bird = spawn(p, EntityType.PHANTOM, 100, 3.5);
            if (bird != null) {
                bird.setNoAi(true);
                d.beasts.add(bird);
            }
        }
        if (beast == 2) {
            add(d.beasts, spawn(p, EntityType.WOLF, 100, 1.3));
            add(d.beasts, spawn(p, EntityType.WOLF, 100, 1.3));
        }
        if (beast == 3) add(d.beasts, spawn(p, EntityType.IRON_GOLEM, 100, 0.8));
        if (beast == 4) add(d.beasts, spawn(p, EntityType.IRON_GOLEM, 400, 1.1));
        for (int i = 0; i < d.beasts.size(); i++) {
            skin(d.beasts.get(i), switch (beast) {
                case 0 -> "rabbit";
                case 1 -> "bird";
                case 2 -> i == 0 ? "wolf_fire" : "wolf_ice";
                case 3 -> "armor";
                default -> "magma";
            });
        }
    }

    // الدرع الحي ياكل الضربات في بلاصتك
    boolean absorb(ServerPlayer p, net.minecraft.world.damagesource.DamageSource source, float amount) {
        Data d = data(p);
        if (d.out != 3 || d.beasts.isEmpty() || !d.beasts.get(0).isAlive()) return false;
        d.beasts.get(0).hurtServer(p.level(), source, amount);
        return true;
    }

    // ---------------- storm katana ----------------

    void katanaSkill(ServerPlayer p, int skill) {
        Data d = data(p);
        long now = System.currentTimeMillis();
        ServerLevel level = p.level();
        if (d.lightningMode) {
            if (skill == 0) golem(p, d);
            else if (d.domain == null) openDomain(p, d);
            else if (mod.pay(p, 5)) strike(p, level, p.pick(40, 1f, false).getLocation(), 14f);
            return;
        }
        if (skill == 2) { // اليدين
            if (mod.pay(p, 20)) {
                d.healUntil = now + 8000L;
                remove(d.hands);
                d.handsAt = now;
                for (String side : new String[]{"hand_right", "hand_left"}) {
                    Mob hand = spawn(p, EntityType.IRON_GOLEM, 40, 0.45);
                    if (hand == null) continue;
                    hand.setNoAi(true);
                    if (side.equals("hand_right")) hand.addTag("myth_right");
                    d.hands.add(hand);
                    skin(hand, side);
                }
                d.liftFrom = p.getY();
                d.lifted = true;
                placeHands(p, d, now);
                mod.sound(p, SoundEvents.ROOTED_DIRT_BREAK);
            }
        } else if (skill == 1) { // الأغصان
            if (!mod.pay(p, 20)) return;
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(20),
                    e -> e != p && !isMinionOf(p, e))) {
                d.roots.add(new Root(e, e.position(), now + 5000L));
                prop(level, "roots", e.position(), 27, 5000L);
            }
            for (int i = 0; i < 10; i++) { // حلقة أغصان دايرة بيك
                double a = i * Math.PI / 5;
                prop(level, "roots", p.position().add(Math.cos(a) * 6, 0, Math.sin(a) * 6), 27, 5000L);
            }
            mod.sound(p, SoundEvents.ROOTS_BREAK);
        } else if (now > d.spiritsUntil && mod.pay(p, 20)) {
            d.spiritsUntil = now + 30_000L;
            remove(d.spirits);
            for (int i = 0; i < 2; i++) {
                Mob spirit = spawn(p, EntityType.IRON_GOLEM, 40, 0.75);
                add(d.spirits, spirit);
                skin(spirit, "spirit");
            }
        }
    }

    private static final Identifier HELD = Identifier.fromNamespaceAndPath("myth", "held_by_hands");

    // اليدين يشدوك ويرفعوك بلوكتين
    private void lift(ServerPlayer p, Data d, long now) {
        AttributeInstance gravity = p.getAttribute(Attributes.GRAVITY);
        if (gravity != null && !gravity.hasModifier(HELD)) {
            gravity.addTransientModifier(new AttributeModifier(HELD, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        double goal = d.liftFrom + 2.0 * Math.min(1.0, (now - d.handsAt) / 2000.0);
        p.setDeltaMovement(0, Math.max(-0.2, Math.min(0.2, (goal - p.getY()) * 0.3)), 0);
        p.hurtMarked = true;
        p.fallDistance = 0;
    }

    private void release(ServerPlayer p, Data d) {
        if (!d.lifted) return;
        d.lifted = false;
        AttributeInstance gravity = p.getAttribute(Attributes.GRAVITY);
        if (gravity != null) gravity.removeModifier(HELD);
        p.fallDistance = 0;
    }

    // يد من كل جهة، شادينك من جنابك
    private void placeHands(ServerPlayer p, Data d, long now) {
        double yaw = Math.toRadians(p.getYRot());
        double close = 1.4 - 0.65 * Math.min(1.0, (now - d.handsAt) / 700.0); // يقربو ويشدوك
        for (Mob hand : d.hands) {
            double side = hand.getTags().contains("myth_right") ? close : -close;
            hand.setPos(p.getX() - Math.cos(yaw) * side, p.getY() - 0.2, p.getZ() - Math.sin(yaw) * side);
            hand.setYRot(p.getYRot());
            hand.yBodyRot = p.getYRot();
        }
    }

    private void golem(ServerPlayer p, Data d) {
        d.golems.removeIf(m -> !m.isAlive());
        boolean inDomain = d.domain != null;
        if (inDomain ? d.golems.size() >= 5 : d.golemStock == 0) {
            say(p, "No golems left");
            return;
        }
        if (!mod.pay(p, inDomain ? 5 : 30)) return;
        if (!inDomain && d.golemStock-- == 2) d.golemsBackAt = System.currentTimeMillis() + FIVE_MINUTES;
        add(d.golems, spawn(p, EntityType.IRON_GOLEM, 100, 1.2));
        particles(p.level(), ParticleTypes.ELECTRIC_SPARK, p.position().add(0, 1, 0), 60, 1.5);
    }

    private void openDomain(ServerPlayer p, Data d) {
        long now = System.currentTimeMillis();
        if (now < d.domainReadyAt) {
            say(p, "Cooldown: " + ((d.domainReadyAt - now) / 1000) + "s");
            return;
        }
        ServerLevel level = p.level();
        if (all.values().stream().anyMatch(o -> o.domain != null && o.domain.level == level
                && o.domain.center.closerThan(p.blockPosition(), Domain.RADIUS * 2 + 5))) {
            say(p, "Another domain is too close");
            return;
        }
        boolean raining = level.isRaining();
        if (!mod.pay(p, raining ? 100 : 200)) return;
        d.domain = new Domain(level, p.blockPosition());
        d.domainInRain = raining;
        d.domainOpenedAt = now;
        d.domainUntil = now + 120_000L;
        d.trapped.clear();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(Domain.RADIUS),
                e -> e != p)) {
            if (e.position().distanceTo(Vec3.atBottomCenterOf(d.domain.center)) < Domain.RADIUS - 2) d.trapped.add(e);
        }
        mod.sound(p, SoundEvents.LIGHTNING_BOLT_THUNDER);
    }

    private void closeDomain(Data d) {
        if (d.domain == null) return;
        d.domain.restore();
        d.domain = null;
        d.trapped.clear();
        d.domainReadyAt = System.currentTimeMillis() + 150_000L;
    }

    boolean isDomainBlock(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
        return all.values().stream().anyMatch(d -> d.domain != null && d.domain.level == level && d.domain.owns(pos));
    }

    // ---------------- events ----------------

    // شاد Shift لمدة 5 ثواني = تبدل الطور
    void hold(ServerPlayer p) {
        Data d = data(p);
        if (p.getMainHandItem().is(mod.soulSword)) {
            d.beastMode = !d.beastMode;
            say(p, d.beastMode ? "Beast mode: " + BEASTS[d.beast] : "Soul mode");
        } else if (p.getMainHandItem().is(mod.stormKatana)) {
            d.lightningMode = !d.lightningMode;
            say(p, d.lightningMode ? "Lightning mode" : "Nature mode");
        }
    }

    void onDamage(LivingEntity victim, ServerPlayer attacker) {
        Data d = data(attacker);
        if (isMinionOf(attacker, victim)) return;
        d.target = victim;
        if (d.lightningMode && attacker.getMainHandItem().is(mod.stormKatana)
                && System.currentTimeMillis() - d.lastHit > 1000) {
            d.lastHit = System.currentTimeMillis();
            d.strike = victim;
        }
    }

    void onDeath(LivingEntity victim, ServerPlayer killer) {
        Data d = data(killer);
        if (killer.getMainHandItem().is(mod.soulSword) && !isMinionOf(killer, victim)) {
            d.souls = Math.min(5, d.souls + 1);
            say(killer, "Souls " + d.souls + "/5");
        }
        if (victim == d.wildMob) {
            killer.setAttached(TAMED, killer.getAttachedOrElse(TAMED, 0) | (1 << d.wild));
            say(killer, BEASTS[d.wild] + " tamed!");
            d.wildMob = null;
        }
    }

    void clear(ServerPlayer p) {
        Data d = data(p);
        dismiss(d);
        remove(d.warriors);
        remove(d.spirits);
        remove(d.golems);
        d.missiles.clear();
        d.roots.clear();
        remove(d.hands);
        d.healUntil = 0;
        release(p, d);
        closeDomain(d);
        if (d.wildMob != null) d.wildMob.discard();
        d.wildMob = null;
    }

    void clearAll(Iterable<ServerPlayer> players) {
        players.forEach(this::clear);
        props.forEach(prop -> prop.display().discard());
        props.clear();
    }

    void resetCooldowns(ServerPlayer p) {
        Data d = data(p);
        java.util.Arrays.fill(d.deadUntil, 0L);
        d.rabbits = 20;
        d.rabbitsBackAt = 0;
        d.golemStock = 2;
        d.domainReadyAt = 0;
    }

    void tick(ServerPlayer p, long ticks) {
        Data d = data(p);
        long now = System.currentTimeMillis();
        ServerLevel level = p.level();
        if (!p.isAlive() || (MythMod.mana(p) == 0 && d.domain == null) || mod.nullified(p)) {
            clear(p);
            return;
        }
        if (d.rabbitsBackAt != 0 && now > d.rabbitsBackAt) {
            d.rabbits = 20;
            d.rabbitsBackAt = 0;
        }
        if (d.golemStock < 2 && now > d.golemsBackAt) d.golemStock = 2;
        if (d.beastMode && p.getMainHandItem().is(mod.soulSword) && ticks % 5 == 0) {
            circle(level, ParticleTypes.SOUL_FIRE_FLAME, p.position(), 1.5, 24);
        }
        if (d.lightningMode && p.getMainHandItem().is(mod.stormKatana) && ticks % 5 == 0) {
            circle(level, ParticleTypes.ELECTRIC_SPARK, p.position(), 1.2, 20);
        }
        if (d.strike != null) {
            LivingEntity victim = d.strike;
            d.strike = null;
            if (victim.isAlive()) strike(p, level, victim.position(), 6f);
        }
        if (now > d.warriorsUntil) remove(d.warriors);
        if (now > d.spiritsUntil) remove(d.spirits);

        for (Missile m : new ArrayList<>(d.missiles)) {
            if (now > m.until() || !m.target().isAlive() || m.target().level() != level) {
                d.missiles.remove(m);
                continue;
            }
            Vec3 to = m.target().position().add(0, 1, 0).subtract(m.pos()[0]);
            m.pos()[0] = m.pos()[0].add(to.normalize().scale(Math.min(0.8, to.length())));
            particles(level, ParticleTypes.SOUL_FIRE_FLAME, m.pos()[0], 8, 0.15);
            if (to.length() < 1) {
                m.target().hurtServer(level, level.damageSources().indirectMagic(p, p), 10f);
                d.missiles.remove(m);
            }
        }

        d.roots.removeIf(r -> now > r.until() || !r.entity().isAlive());
        for (Root r : d.roots) {
            r.entity().teleportTo(r.pos().x, r.pos().y, r.pos().z);
            r.entity().setDeltaMovement(Vec3.ZERO);
            r.entity().hurtMarked = true;
            if (ticks % 4 == 0) particles(level, ParticleTypes.HAPPY_VILLAGER, r.pos().add(0, 0.4, 0), 8, 0.4);
        }

        d.hands.removeIf(hand -> !hand.isAlive());
        if (now >= d.healUntil || d.hands.isEmpty()) {
            remove(d.hands);
            d.healUntil = 0;
            release(p, d);
        } else {
            lift(p, d, now);
            placeHands(p, d, now);
        }
        if (now < d.healUntil) {
            particles(level, ParticleTypes.HAPPY_VILLAGER, p.position().add(0, 1, 0), 6, 0.4);
            if (ticks % 20 == 0) p.heal(3f);
        }

        LivingEntity target = findTarget(p, d);
        command(p, d.warriors, target, 8f, ticks);
        command(p, d.spirits, target, 6f, ticks);
        command(p, d.golems, target, 10f, ticks);
        tickBeasts(p, d, target, ticks, now);
        tickDomain(p, d, ticks, now);
    }

    private void tickBeasts(ServerPlayer p, Data d, LivingEntity target, long ticks, long now) {
        if (d.wildMob != null && d.wildMob.isAlive()) {
            d.wildMob.setTarget(p);
            if (ticks % 10 == 0) d.wildMob.getNavigation().moveTo(p, 1.2);
            if (ticks % 30 == 0 && d.wildMob.distanceToSqr(p) < 9) {
                p.hurtServer(p.level(), p.level().damageSources().mobAttack(d.wildMob), 4f);
            }
        }
        if (d.out < 0) return;
        d.beasts.removeIf(m -> !m.isAlive());
        if (d.beasts.isEmpty()) {
            d.deadUntil[d.out] = now + FIVE_MINUTES;
            if (d.out == 0) {
                d.rabbits = 20;
                d.rabbitsBackAt = 0;
            }
            d.out = -1;
            return;
        }
        if (d.out == 1) {
            tickBird(p, d.beasts.get(0), target, ticks);
            return;
        }
        float damage = new float[]{2f, 0f, 7f, 5f, 16f}[d.out];
        if (d.out == 4) target = weakest(p, d, target);
        command(p, d.beasts, target, damage, ticks);
        if (target == null) return;
        if (d.out == 2 && ticks % 20 == 0 && !d.beasts.isEmpty()) { // نار وجليد
            if (d.beasts.get(0).distanceToSqr(target) < 9) target.setRemainingFireTicks(60);
            if (d.beasts.get(d.beasts.size() - 1).distanceToSqr(target) < 9) target.setTicksFrozen(300);
        }
        if (d.out == 4 && !d.beasts.isEmpty()) tickMagma(p, d, d.beasts.get(0), target, ticks, now);
    }

    private void tickBird(ServerPlayer p, Mob bird, LivingEntity target, long ticks) {
        bird.clearFire();
        Vec3 goal;
        double speed = 0.5;
        if (p.getVehicle() == bird) {
            goal = bird.position().add(p.getLookAngle().scale(2));
            speed = 0.9;
        } else if (target != null) {
            boolean diving = (ticks / 60) % 2 == 0;
            goal = target.position().add(0, diving ? 1 : 10, 0);
            if (diving && ticks % 10 == 0 && bird.distanceToSqr(target) < 16) {
                target.hurtServer(p.level(), p.level().damageSources().mobAttack(bird), 8f);
                target.setDeltaMovement(0, 0.8, 0);
                target.hurtMarked = true;
            }
        } else {
            goal = p.position().add(0, 5, 0);
        }
        Vec3 step = goal.subtract(bird.position());
        if (step.length() > speed) step = step.normalize().scale(speed);
        bird.setPos(bird.getX() + step.x, bird.getY() + step.y, bird.getZ() + step.z);
        bird.setYRot(p.getYRot());
    }

    private void tickMagma(ServerPlayer p, Data d, Mob titan, LivingEntity target, long ticks, long now) {
        ServerLevel level = p.level();
        titan.clearFire();
        // ذكاء: ينقز على البعيد ولا اللي يهرب
        if (d.grabbed == null && ticks % 40 == 0 && titan.onGround() && titan.distanceToSqr(target) > 49) {
            Vec3 jump = target.position().subtract(titan.position()).multiply(1, 0, 1);
            jump = jump.normalize().scale(Math.min(1.6, jump.length() / 8));
            titan.setDeltaMovement(jump.x, 0.7, jump.z);
            titan.hurtMarked = true;
        }
        particles(level, ParticleTypes.FLAME, titan.position().add(0, 2, 0), 4, 0.8);
        if (d.grabbed != null) {
            if (now - d.grabbedAt > 900) { // يغرسو في الأرض
                d.grabbed.setDeltaMovement(0, -2.5, 0);
                d.grabbed.hurtMarked = true;
                d.grabbed.hurtServer(level, level.damageSources().mobAttack(titan), 18f);
                d.grabbed.setRemainingFireTicks(100);
                d.grabbed = null;
            }
        } else if (now > d.magmaAt && titan.distanceToSqr(target) < 25) {
            d.magmaAt = now + 8000L;
            d.grabbed = target;
            d.grabbedAt = now;
            target.setDeltaMovement(0, 1.2, 0);
            target.hurtMarked = true;
        } else if (ticks % 40 == 0) {
            Vec3 from = titan.position().add(0, titan.getBbHeight(), 0);
            Entity ball = EntityType.SMALL_FIREBALL.create(level, EntitySpawnReason.TRIGGERED);
            if (ball != null) {
                ball.setPos(from.x, from.y, from.z);
                // يصوب وين رايح العدو ماشي وين راه
                Vec3 aim = target.position().add(0, 1, 0).add(target.getDeltaMovement().multiply(10, 0, 10));
                ball.setDeltaMovement(aim.subtract(from).normalize());
                if (ball instanceof Projectile projectile) projectile.setOwner(titan);
                level.addFreshEntity(ball);
            }
        }
    }

    // المجال كلو سحابة سوداء
    private void cloud(ServerPlayer p, ServerLevel level, Vec3 center) {
        // فوق الأرض، دايرة على كل لاعب داخل المجال باش تبان من قريب
        for (ServerPlayer viewer : level.players()) {
            if (viewer.position().distanceTo(center) > Domain.RADIUS) continue;
            level.sendParticles(ParticleTypes.LARGE_SMOKE, viewer.getX(), center.y + 0.3, viewer.getZ(),
                    120, 12, 0.3, 12, 0.005);
            level.sendParticles(ParticleTypes.SQUID_INK, viewer.getX(), center.y + 9, viewer.getZ(),
                    40, 14, 4, 14, 0.005);
        }
        for (int i = 0; i < 40; i++) { // غيوم على الحيط
            double a = p.getRandom().nextDouble() * Math.PI * 2;
            double r = Domain.RADIUS - 3;
            level.sendParticles(ParticleTypes.LARGE_SMOKE, center.x + Math.cos(a) * r,
                    center.y + p.getRandom().nextDouble() * 20, center.z + Math.sin(a) * r, 4, 1, 1, 1, 0.01);
        }
    }

    private void tickDomain(ServerPlayer p, Data d, long ticks, long now) {
        if (d.domain == null) return;
        ServerLevel level = d.domain.level;
        Vec3 center = Vec3.atBottomCenterOf(d.domain.center);
        // 20 ثانية على الأقل حتى إذا خلاصت المانا
        if (p.level() != level || now > d.domainUntil || (d.domainInRain && !level.isRaining())
                || (MythMod.mana(p) == 0 && now - d.domainOpenedAt > 20_000L)
                || p.position().distanceTo(center) > Domain.RADIUS + 5) {
            closeDomain(d);
            return;
        }
        d.domain.build();
        if (ticks % 4 == 0) cloud(p, level, center);
        if (ticks % 20 == 0) p.setAttached(MythMod.MANA, Math.max(0, MythMod.mana(p) - 2)); // -1 بعد الشحن
        if (ticks % 30 == 0) { // برق على السيوف العملاقة
            for (int[] side : new int[][]{{10, 0}, {-10, 0}, {0, 10}, {0, -10}}) {
                LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
                if (bolt == null) continue;
                bolt.setPos(center.x + side[0], center.y + 20, center.z + side[1]);
                bolt.setVisualOnly(true);
                level.addFreshEntity(bolt);
            }
        }
        d.trapped.removeIf(e -> !e.isAlive() || e.level() != level);
        for (LivingEntity e : d.trapped) { // اللي يخرج يتكهرب ويرجع
            if (e.position().distanceTo(center) > Domain.RADIUS - 1) {
                Vec3 back = center.add(e.position().subtract(center).normalize().scale(Domain.RADIUS - 8));
                e.teleportTo(back.x, center.y + 1, back.z);
                strike(p, level, new Vec3(back.x, center.y + 1, back.z), 8f);
            }
        }
    }
}
