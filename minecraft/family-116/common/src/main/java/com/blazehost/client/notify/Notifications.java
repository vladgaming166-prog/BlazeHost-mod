package com.blazehost.client.notify;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

import java.util.ArrayDeque;
import java.util.Deque;

public final class Notifications {
    private static final Deque<String> CHAT_QUEUE = new ArrayDeque<>();
    private static final Deque<String> TOAST_QUEUE = new ArrayDeque<>();

    private Notifications() {
    }

    public static void chat(String message) {
        synchronized (CHAT_QUEUE) {
            CHAT_QUEUE.addLast(message);
        }
    }

    public static void toast(String message) {
        synchronized (TOAST_QUEUE) {
            TOAST_QUEUE.addLast(message);
        }
    }

    public static void tick(Minecraft minecraft) {
        if (minecraft.player == null) {
            return;
        }
        synchronized (CHAT_QUEUE) {
            while (!CHAT_QUEUE.isEmpty()) {
                minecraft.player.displayClientMessage(Component.literal(CHAT_QUEUE.removeFirst()), false);
            }
        }
        synchronized (TOAST_QUEUE) {
            while (!TOAST_QUEUE.isEmpty()) {
                String text = TOAST_QUEUE.removeFirst();
                minecraft.getToastManager().addToast(new SystemToast(
                        SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                        Component.literal("BlazeHost"),
                        Component.literal(text.replace("§a", "").replace("§7", "").replace("§e", "").replace("§c", ""))
                ));
            }
        }
    }
}
