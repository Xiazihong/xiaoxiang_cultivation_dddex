package com.dddex.xiaoxiang.client;

import com.xiaoxiang.cultivation.client.screen.SectScreen;
import com.xiaoxiang.cultivation.cultivation.realm.Realm;
import com.xiaoxiang.cultivation.cultivation.realm.SubStage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/**
 * 反射访问原模组 SectScreen 的私有成员卡数据，用于绘制“重”印记与悬浮提示。
 * 原模组内部类型为包私有 record，附属无法在编译期引用。
 */
public final class XddSectUiAccess {
    /** 成员卡矩形（局部坐标）。 */
    public record RespawnRect(int x, int y, int w, UUID member) {
    }

    private static Field memberRectsField;
    private static Method rectX;
    private static Method rectY;
    private static Method rectW;
    private static Method rectH;
    private static Method rectMember;
    private static Method memberId;
    private static Method memberHallId;
    private static Method hallNameMethod;
    private static Field viewportField;
    private static Method vpLeft;
    private static Method vpTop;
    private static Method vpScale;
    private static boolean failed;

    private XddSectUiAccess() {
    }

    /** 当前帧渲染出的、处于重生状态的成员卡矩形。 */
    public static List<RespawnRect> respawningRects(SectScreen screen) {
        if (!prepare()) {
            return Collections.emptyList();
        }
        try {
            Object value = memberRectsField.get(screen);
            if (!(value instanceof List<?> rects) || rects.isEmpty()) {
                return Collections.emptyList();
            }
            List<RespawnRect> result = new ArrayList<>();
            for (Object rect : rects) {
                UUID member = memberUuid(rectMember.invoke(rect));
                if (member != null && XddRespawnClient.isRespawning(member)) {
                    result.add(new RespawnRect(
                            (int) rectX.invoke(rect),
                            (int) rectY.invoke(rect),
                            (int) rectW.invoke(rect),
                            member));
                }
            }
            return result;
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            return Collections.emptyList();
        }
    }

    /** 局部坐标命中的重生成员。 */
    public static UUID respawningAt(SectScreen screen, int localX, int localY) {
        if (!prepare()) {
            return null;
        }
        try {
            Object value = memberRectsField.get(screen);
            if (!(value instanceof List<?> rects)) {
                return null;
            }
            for (Object rect : rects) {
                int x = (int) rectX.invoke(rect);
                int y = (int) rectY.invoke(rect);
                int w = (int) rectW.invoke(rect);
                int h = (int) rectH.invoke(rect);
                if (localX >= x && localX < x + w && localY >= y && localY < y + h) {
                    UUID member = memberUuid(rectMember.invoke(rect));
                    return member != null && XddRespawnClient.isRespawning(member) ? member : null;
                }
            }
            return null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            return null;
        }
    }

    /** 重生状态悬浮提示：重生状态 / 修为 / 所处堂。 */
    public static List<Component> tooltip(SectScreen screen, UUID member) {
        XddRespawnClient.Entry entry = XddRespawnClient.entry(member);
        if (entry == null) {
            return Collections.emptyList();
        }
        long remainTicks = XddRespawnClient.remainingTicks(member);
        long totalSeconds = (remainTicks + 19L) / 20L;
        List<Component> lines = new ArrayList<>(3);
        lines.add(Component.translatable("xdd.respawn.tooltip.state",
                totalSeconds / 60L, totalSeconds % 60L).withStyle(ChatFormatting.GOLD));
        lines.add(Component.translatable("xdd.respawn.tooltip.realm", realmText(entry))
                .withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("xdd.respawn.tooltip.hall", hallText(screen, entry.hallId()))
                .withStyle(ChatFormatting.GRAY));
        return lines;
    }

    /** 屏幕局部坐标 → 屏幕坐标的视口参数：left, top, scale。 */
    public static float[] viewport(SectScreen screen) {
        if (!prepare()) {
            return null;
        }
        try {
            Object vp = viewportField.get(screen);
            if (vp == null) {
                return null;
            }
            return new float[]{(float) vpLeft.invoke(vp), (float) vpTop.invoke(vp), (float) vpScale.invoke(vp)};
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            return null;
        }
    }

    private static Component realmText(XddRespawnClient.Entry entry) {
        Realm realm = entry.realmId() == null || entry.realmId().isBlank() ? null : Realm.byId(entry.realmId());
        SubStage stage = entry.subStageId() == null || entry.subStageId().isBlank() ? null : SubStage.byId(entry.subStageId());
        if (realm == null && stage == null) {
            return Component.translatable("xdd.respawn.unknown");
        }
        Component text = realm == null ? Component.empty() : realm.displayName();
        if (stage != null) {
            text = text.copy().append(" ").append(stage.displayName());
        }
        return text;
    }

    private static Component hallText(SectScreen screen, String hallId) {
        if (hallId == null || hallId.isBlank()) {
            return Component.translatable("xdd.respawn.tooltip.hall.none");
        }
        if (hallNameMethod != null) {
            try {
                Object value = hallNameMethod.invoke(screen, hallId);
                if (value instanceof Component component) {
                    return component;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // 回退到原始 id
            }
        }
        return Component.literal(hallId);
    }

    private static UUID memberUuid(Object member) throws ReflectiveOperationException {
        if (member == null) {
            return null;
        }
        Object id = memberId.invoke(member);
        return id instanceof String text ? XddRespawnClient.parse(text) : null;
    }

    private static boolean prepare() {
        if (failed) {
            return false;
        }
        if (memberRectsField != null) {
            return true;
        }
        try {
            memberRectsField = SectScreen.class.getDeclaredField("memberRects");
            memberRectsField.setAccessible(true);
            Method[] rectMethods = accessorsFor(SectScreen.class, "MemberRect");
            rectX = rectMethods[0];
            rectY = rectMethods[1];
            rectW = rectMethods[2];
            rectH = rectMethods[3];
            rectMember = rectMethods[4];
            Method[] memberMethods = accessorsFor(SectScreen.class, "MemberRow");
            memberId = memberMethods[0];
            memberHallId = memberMethods[1];
            viewportField = SectScreen.class.getDeclaredField("lastViewport");
            viewportField.setAccessible(true);
            Method[] vpMethods = accessorsFor(SectScreen.class, "SectViewport");
            vpLeft = vpMethods[0];
            vpTop = vpMethods[1];
            vpScale = vpMethods[2];
            hallNameMethod = SectScreen.class.getDeclaredMethod("hallName", String.class);
            hallNameMethod.setAccessible(true);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            return false;
        }
    }

    /** 反射嵌套 record 的方法，按名称顺序返回。 */
    private static Method[] accessorsFor(Class<?> owner, String nestedSimpleName) throws ReflectiveOperationException {
        List<Class<?>> nested = new ArrayList<>();
        for (Class<?> candidate : owner.getDeclaredClasses()) {
            if (candidate.getSimpleName().equals(nestedSimpleName)) {
                nested.add(candidate);
            }
        }
        if (nested.isEmpty()) {
            throw new NoSuchFieldException(nestedSimpleName);
        }
        Class<?> type = nested.get(0);
        return switch (nestedSimpleName) {
            case "MemberRect" -> new Method[]{
                    method(type, "x"), method(type, "y"), method(type, "w"),
                    method(type, "h"), method(type, "member")};
            case "MemberRow" -> new Method[]{method(type, "id"), method(type, "hallId")};
            case "SectViewport" -> new Method[]{
                    method(type, "left"), method(type, "top"), method(type, "scale")};
            default -> throw new NoSuchFieldException(nestedSimpleName);
        };
    }

    private static Method method(Class<?> owner, String name) throws NoSuchMethodException {
        Method method = owner.getDeclaredMethod(name);
        method.setAccessible(true);
        return method;
    }
}
