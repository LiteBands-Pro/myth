package me.server.myth;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import com.mojang.serialization.Codec;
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
        final long[] deadUntil = new long[5];
        int rabbits = 20, golemStock = 2;
        long rabbitsBackAt, golemsBackAt, warriorsUntil, spiritsUntil, healUntil, lastHit, lastStrike, magmaAt;
        LivingEntity target, grabbed, strike;
        long grabbedAt;
        Vec3 domain;
        ServerLevel domainLevel;
        long domainUntil, domainReadyAt;
    }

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
        return d.beasts.contains(e) || d.warriors.contains(e) || d.spirits.contains(e) || d.golems.contains(e);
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

    private void command(ServerPlayer p, List<Mob> list, LivingEntity target, float damage, long ticks) {
        list.removeIf(m -> !m.isAlive());
        for (Mob mob : new ArrayList<>(list)) {
            if (mob.level() != p.level()) {
                mob.discard();
                continue;
            }
            mob.setTarget(target);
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

    private void cycle(ServerPlayer p, Data d) {
        d.beast = (d.beast + 1) % BEASTS.length;
        boolean tamed = (p.getAttachedOrElse(TAMED, 0) & (1 << d.beast)) != 0;
        long left = (d.deadUntil[d.beast] - System.currentTimeMillis()) / 1000;
        say(p, BEASTS[d.beast] + (left > 0 ? " (" + left + "s)" : tamed ? "" : " (wild)"));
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
            double[] scale = {2.5, 2.5, 1.5, 1, 1.8};
            d.wild = beast;
            d.wildMob = spawn(p, wild[beast], health[beast], scale[beast]);
            if (d.wildMob != null) d.wildMob.setTarget(p);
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
        if (beast == 4) add(d.beasts, spawn(p, EntityType.IRON_GOLEM, 400, 2.2));
    }

    // الدرع الحي ياكل الضربات في بلاصتك
    boolean absorb(ServerPlayer p, net.minecraft.world.damagesource.DamageSource source, float amount) {
        Data d = data(p);
        if (d.out != 3 || d.beasts.isEmpty() || !d.beasts.get(0).isAlive()) return false;
        d.beasts.get(0).hurtServer(p.level(), source, amount);
        return true;
    }

    // ---------------- storm katana ----------------

    void katanaUse(ServerPlayer p, boolean sneaking, boolean doubleTap) {
        Data d = data(p);
        long now = System.currentTimeMillis();
        ServerLevel level = p.level();
        if (d.domain != null) { // داخل المجال
            if (mod.pay(p, 5)) strike(p, level, p.pick(40, 1f, false).getLocation(), 14f);
            return;
        }
        if (d.lightningMode) {
            if (sneaking) openDomain(p, d);
            return;
        }
        if (sneaking && doubleTap) { // اليد الشافية
            if (mod.pay(p, 20)) {
                d.healUntil = now + 8000L;
                mod.sound(p, SoundEvents.ROOTED_DIRT_BREAK);
            }
        } else if (sneaking) { // الأغصان
            if (!mod.pay(p, 20)) return;
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(20),
                    e -> e != p && !isMinionOf(p, e))) {
                d.roots.add(new Root(e, e.position(), now + 5000L));
            }
            mod.sound(p, SoundEvents.ROOTS_BREAK);
        } else if (now > d.spiritsUntil && mod.pay(p, 20)) {
            d.spiritsUntil = now + 30_000L;
            remove(d.spirits);
            add(d.spirits, spawn(p, EntityType.BOGGED, 40, 1.1));
            add(d.spirits, spawn(p, EntityType.BOGGED, 40, 1.1));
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
        if (!p.level().isRaining()) {
            say(p, "The domain needs a storm");
            return;
        }
        if (now < d.domainReadyAt) {
            say(p, "Cooldown: " + ((d.domainReadyAt - now) / 1000) + "s");
            return;
        }
        if (!mod.pay(p, 100)) return;
        d.domain = p.position();
        d.domainLevel = p.level();
        d.domainUntil = now + 120_000L;
        mod.sound(p, SoundEvents.LIGHTNING_BOLT_THUNDER);
    }

    private void closeDomain(Data d) {
        if (d.domain == null) return;
        d.domain = null;
        d.domainReadyAt = System.currentTimeMillis() + 150_000L;
    }

    // ---------------- events ----------------

    void tap(ServerPlayer p, boolean doubleTap) {
        Data d = data(p);
        if (p.getMainHandItem().is(mod.soulSword) && d.beastMode) cycle(p, d);
        else if (p.getMainHandItem().is(mod.stormKatana) && d.lightningMode && doubleTap) golem(p, d);
    }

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
        closeDomain(d);
        if (d.wildMob != null) d.wildMob.discard();
        d.wildMob = null;
    }

    void clearAll(Iterable<ServerPlayer> players) {
        players.forEach(this::clear);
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
        if (!p.isAlive() || MythMod.mana(p) == 0 || mod.nullified(p)) {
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

        if (now < d.healUntil) {
            particles(level, ParticleTypes.HAPPY_VILLAGER, p.position().add(1, 0.8, 0), 6, 0.3);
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
        } else if (ticks % 60 == 0) {
            Vec3 from = titan.position().add(0, titan.getBbHeight(), 0);
            Entity ball = EntityType.SMALL_FIREBALL.create(level, EntitySpawnReason.TRIGGERED);
            if (ball != null) {
                ball.setPos(from.x, from.y, from.z);
                ball.setDeltaMovement(target.position().subtract(from).normalize());
                if (ball instanceof Projectile projectile) projectile.setOwner(titan);
                level.addFreshEntity(ball);
            }
        }
    }

    private void tickDomain(ServerPlayer p, Data d, long ticks, long now) {
        if (d.domain == null) return;
        ServerLevel level = d.domainLevel;
        if (p.level() != level || now > d.domainUntil || !level.isRaining() || p.position().distanceTo(d.domain) > 25) {
            closeDomain(d);
            return;
        }
        if (ticks % 20 == 0) p.setAttached(MythMod.MANA, Math.max(0, MythMod.mana(p) - 2)); // -1 بعد الشحن
        if (ticks % 5 == 0) {
            circle(level, ParticleTypes.ELECTRIC_SPARK, d.domain, 15, 90);
            circle(level, ParticleTypes.ELECTRIC_SPARK, d.domain.add(0, 3, 0), 15, 60);
            for (int i = 0; i < 4; i++) { // 4 سيوف عملاقة
                double a = i * Math.PI / 2;
                Vec3 base = d.domain.add(Math.cos(a) * 15, 0, Math.sin(a) * 15);
                for (int y = 0; y < 16; y++) particles(level, ParticleTypes.END_ROD, base.add(0, y * 0.6, 0), 2, 0.1);
            }
        }
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(50),
                e -> e != p && !isMinionOf(p, e))) {
            double distance = e.position().distanceTo(d.domain);
            if (distance > 15 && distance < 22) { // اللي يخرج يتكهرب ويرجع
                Vec3 back = d.domain.add(e.position().subtract(d.domain).normalize().scale(13));
                e.teleportTo(back.x, back.y, back.z);
                strike(p, level, back, 8f);
            }
        }
    }
}
