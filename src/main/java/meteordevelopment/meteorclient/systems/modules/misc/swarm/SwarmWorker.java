/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.modules.misc.swarm;

import meteordevelopment.meteorclient.commands.Commands;
import meteordevelopment.meteorclient.pathing.PathManagers;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import net.minecraft.world.level.block.Block;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.ArrayBlockingQueue;

import static meteordevelopment.meteorclient.MeteorClient.mc;

public class SwarmWorker extends Thread {
    private Socket socket;
    private final ArrayBlockingQueue<String> commands = new ArrayBlockingQueue<>(32);
    public Block target;

    public SwarmWorker(String ip, int port) {
        try {
            socket = new Socket(ip, port);
        } catch (Exception e) {
            socket = null;
            ChatUtils.warningPrefix("Swarm", "Server not found at %s on port %s.", ip, port);
            e.printStackTrace();
        }

        if (socket != null) start();
    }

    @Override
    public void run() {
        ChatUtils.infoPrefix("Swarm", "Connected to Swarm host on at %s on port %s.", getIp(socket.getInetAddress().getHostAddress()), socket.getPort());

        try (DataInputStream in = new DataInputStream(socket.getInputStream())) {
            while (!isInterrupted()) {
                String command = in.readUTF();
                if (SwarmCommandPolicy.allowsRemote(command)) commands.offer(command);
            }
        } catch (IOException e) {
            if (!isInterrupted()) {
                interrupt();
                commands.clear();
                mc.execute(() -> {
                    if (Modules.get().get(Swarm.class).worker == this) disconnect();
                });
            }
        }
    }

    public void disconnect() {
        interrupt();
        commands.clear();
        target = null;
        if (socket == null) return;

        try {
            socket.close();
        } catch (IOException e) {
            e.printStackTrace();
        }

        PathManagers.get().stop();

        ChatUtils.infoPrefix("Swarm", "Disconnected from host.");
    }

    public void tick() {
        if (isInterrupted()) return;
        String command = commands.poll();
        if (command != null) {
            try {
                Commands.dispatch(command);
            } catch (Exception _) {
                // An invalid worker command must not interrupt the game tick.
            }
        }

        if (target == null) return;

        PathManagers.get().stop();
        PathManagers.get().mine(target);

        target = null;
    }

    public String getConnection() {
        return getIp(socket.getInetAddress().getHostAddress()) + ":" + socket.getPort();
    }

    private String getIp(String ip) {
        return ip.equals("127.0.0.1") ? "localhost" : ip;
    }
}
