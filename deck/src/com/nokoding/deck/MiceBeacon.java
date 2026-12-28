package com.nokoding.deck;

import android.content.Context;
import android.net.wifi.ScanResult;
import android.net.wifi.p2p.WifiP2pDevice;
import android.net.wifi.p2p.WifiP2pGroup;
import android.net.wifi.p2p.WifiP2pInfo;
import android.net.wifi.p2p.WifiP2pManager;
import android.net.wifi.p2p.WifiP2pWfdInfo;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Makes the TV show up under Win+K. NOT part of the app's process: adb starts it with app_process as the shell user
 * (MiceBeaconStarter), because only that user may add to the TV's Wi-Fi Direct probe responses what
 * [MS-MICE] requires there. It sets the Wi-Fi Display sink element and the MICE vendor element, listens for
 * computers, and takes it all down when the socket to the receiver closes, which also happens when the receiver
 * dies. Hidden calls are by name. The order of the steps is MiceBeaconPlan's. Not run on a TV.
 */
@android.annotation.SuppressLint({ "PrivateApi", "DiscouragedPrivateApi", "MissingPermission", "NewApi", "BlockedPrivateApi", "SoonBlockedPrivateApi" })
public final class MiceBeacon {
    private static final String NAME_FILE = "/data/local/tmp/deck-mice-name";

    private final WifiP2pManager manager;
    private final WifiP2pManager.Channel channel;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final PrintStream out;
    private final MiceBeaconPlan plan = new MiceBeaconPlan();
    private String oldName, name;
    private List<ScanResult.InformationElement> ie;
    private boolean ready;
    /** A cast is on, also when that was said before this helper was ready. */
    private boolean hushed;
    /** The Wi-Fi Direct group the receiver was told about, by its network name. */
    private String told;
    private Runnable pending;

    private MiceBeacon(WifiP2pManager manager, WifiP2pManager.Channel channel, PrintStream out) {
        this.manager = manager;
        this.channel = channel;
        this.out = out;
    }

    /** Arguments: port, token, name (MiceIe.hex), IP address. */
    @SuppressWarnings("deprecation")
    public static void main(String[] args) {
        if (args.length < 4) return;
        Socket s = null;
        PrintStream out = null;
        try {
            s = new Socket(InetAddress.getByName("127.0.0.1"), Integer.parseInt(args[0]));
            out = new PrintStream(s.getOutputStream(), true, "UTF-8");
            out.println(args[1]);
            Looper.prepareMainLooper();
            Context c = shellContext();
            WifiP2pManager m = (WifiP2pManager) c.getSystemService(Context.WIFI_P2P_SERVICE);
            WifiP2pManager.Channel ch = m == null ? null : m.initialize(c, Looper.getMainLooper(), null);
            if (ch == null) {
                out.println("NO THIS TV HAS NO WI-FI DIRECT");
                return;
            }
            MiceBeacon b = new MiceBeacon(m, ch, out);
            b.start(MiceIe.unhex(args[2]), args[3]);
            b.read(s);
            Looper.loop();
        } catch (Throwable t) {
            Throwable why = t.getCause() != null ? t.getCause() : t;
            if (out != null) out.println("NO THE BEACON FAILED: " + why.getClass().getSimpleName());
        }
    }

    /** A Context whose package, caller name and attribution source all say com.android.shell, which is what this user is. */
    private static Context shellContext() throws Exception {
        Class<?> at = Class.forName("android.app.ActivityThread");
        Object thread = at.getMethod("systemMain").invoke(null);
        Context system = (Context) at.getMethod("getSystemContext").invoke(thread);
        return MiceShellContext.wrap(system);
    }

    private void start(String name, String ip) throws Exception {
        boolean supported = (Boolean) WifiP2pManager.class.getMethod("isSetVendorElementsSupported").invoke(manager);
        if (!supported) {
            out.println("NO THIS TV'S WI-FI CANNOT SEND THE WINDOWS BEACON");
            System.exit(0);
        }
        // the name a computer lists is the Wi-Fi Direct device name: borrow it, and give it back later
        this.name = name;
        ie = Collections.singletonList(ScanResult.InformationElement.class
                .getConstructor(int.class, int.class, byte[].class)
                .newInstance(221, 0, MiceIe.elementBody(MiceIe.hostName(name), ip)));
        manager.requestDeviceInfo(channel, (WifiP2pDevice d) -> {
            keepName(d == null ? null : d.deviceName);
            ready = true;
            if (!hushed) run(plan.start());
        });
    }

    /** The TV's own name, kept in a file so that a restarted helper does not take the receiver's name for it. */
    private void keepName(String now) {
        File f = new File(NAME_FILE);
        try {
            if (f.exists()) {
                oldName = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            } else if (now != null && !now.isEmpty()) {
                oldName = now;
                Files.write(f.toPath(), now.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            oldName = now;
        }
    }

    /** Sends what the plan has to say, then does its next step. Only ever one step waits. */
    private void run(MiceBeaconPlan.Do next) {
        for (String line : plan.take()) out.println(line);
        if (next.what == MiceBeaconPlan.NONE) return;
        if (pending != null) main.removeCallbacks(pending);
        pending = () -> {
            switch (next.what) {
                case MiceBeaconPlan.ARM:
                    arm(next.turn);
                    break;
                case MiceBeaconPlan.SEARCH:
                    search(next.turn);
                    break;
                case MiceBeaconPlan.LOOK:
                    look(next.turn);
                    break;
                default:
                    quiet();
            }
        };
        main.postDelayed(pending, next.afterMs);
    }

    /** The answer to one step. */
    private interface Answer {
        /** code is -1 for accepted. */
        void got(int code);
    }

    private static WifiP2pManager.ActionListener answer(Answer a) {
        return new WifiP2pManager.ActionListener() {
            @Override
            public void onSuccess() {
                a.got(-1);
            }

            @Override
            public void onFailure(int reason) {
                a.got(reason);
            }
        };
    }

    /** The name, the sink element and the vendor element. */
    private void arm(int turn) {
        try {
            call("setDeviceName", String.class, name, answer(code -> {
                if (code >= 0) plan.nameRefused(code);
            }));
            WifiP2pWfdInfo wfd = new WifiP2pWfdInfo();
            wfd.setEnabled(true);
            wfd.setDeviceType(WifiP2pWfdInfo.DEVICE_TYPE_PRIMARY_SINK);
            wfd.setSessionAvailable(true);
            wfd.setControlPort(7236);
            wfd.setMaxThroughput(50);
            call("setWfdInfo", WifiP2pWfdInfo.class, wfd, answer(code -> {
                if (code >= 0) plan.sinkRefused(code);
            }));
            vendor(ie, answer(code -> {
                if (code < 0) {
                    run(plan.elementSet(turn));
                    return;
                }
                run(plan.elementRefused(turn, code));
            }));
        } catch (Exception e) {
            Throwable why = e.getCause() != null ? e.getCause() : e;
            out.println("NO THE BEACON FAILED: " + why.getClass().getSimpleName());
        }
    }

    private void vendor(List<ScanResult.InformationElement> list, WifiP2pManager.ActionListener l) throws Exception {
        WifiP2pManager.class.getMethod("setVendorElements", WifiP2pManager.Channel.class, List.class, WifiP2pManager.ActionListener.class)
                .invoke(manager, channel, list, l);
    }

    private void call(String method, Class<?> type, Object value, WifiP2pManager.ActionListener l) throws Exception {
        WifiP2pManager.class.getMethod(method, WifiP2pManager.Channel.class, type, WifiP2pManager.ActionListener.class)
                .invoke(manager, channel, value, l);
    }

    /** A search hands the element to the Wi-Fi driver, so computers can see it while it runs. */
    private void search(int turn) {
        WifiP2pManager.ActionListener full = answer(code -> run(code < 0 ? plan.searchStarted(turn) : plan.searchRefused(turn, code)));
        // 2.51.1: only the three channels computers look on. A full search starts with every channel there is, and the
        // TV's own Wi-Fi stood still for up to two seconds each time.
        try {
            if ((Boolean) WifiP2pManager.class.getMethod("isChannelConstrainedDiscoverySupported").invoke(manager)) {
                WifiP2pManager.class.getMethod("discoverPeersOnSocialChannels", WifiP2pManager.Channel.class, WifiP2pManager.ActionListener.class)
                        .invoke(manager, channel, answer(code -> {
                            if (code < 0) run(plan.searchStarted(turn));
                            else manager.discoverPeers(channel, full);
                        }));
                return;
            }
        } catch (ReflectiveOperationException e) {
            // the plain search then
        }
        manager.discoverPeers(channel, full);
    }

    /** Has a computer joined over Wi-Fi Direct, and if not, does the search still run? */
    private void look(int turn) {
        manager.requestGroupInfo(channel, group -> {
            if (group != null) {
                manager.requestConnectionInfo(channel, info -> joined(group, info));
                run(plan.looked(turn, MiceBeaconPlan.JOINED));
                return;
            }
            told = null;
            manager.requestDiscoveryState(channel, state -> run(plan.looked(turn,
                    state == WifiP2pManager.WIFI_P2P_DISCOVERY_STARTED ? MiceBeaconPlan.SEARCHING : MiceBeaconPlan.STOPPED)));
        });
    }

    /** 2.51: tells the receiver, once, where the computer that joined can be reached. It has no address at first. */
    private void joined(WifiP2pGroup group, WifiP2pInfo info) {
        String key = String.valueOf(group.getNetworkName());
        if (info == null || !info.groupFormed || key.equals(told)) return;
        WifiP2pDevice computer = group.getOwner();
        String ip = null;
        if (!info.isGroupOwner) {
            if (info.groupOwnerAddress != null) ip = info.groupOwnerAddress.getHostAddress();
        } else if (!group.getClientList().isEmpty()) {
            computer = group.getClientList().iterator().next();
            ip = MiceDirect.neighbour(neighbours(group.getInterface()));
        }
        if (ip == null) return;
        told = key;
        WifiP2pWfdInfo wfd = computer == null ? null : computer.getWfdInfo();
        out.println(MiceDirect.line(ip, wfd == null ? 0 : wfd.getControlPort(), computer == null ? "" : computer.deviceName));
    }

    /** Only when the TV ended up running the group: the computer's address is then in the neighbour list. */
    private static String neighbours(String iface) {
        if (iface == null || !iface.matches("[A-Za-z0-9_-]{1,32}")) return "";
        try {
            Process p = new ProcessBuilder("ip", "-4", "neigh", "show", "dev", iface).redirectErrorStream(true).start();
            StringBuilder b = new StringBuilder();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                for (String l; b.length() < 4096 && (l = in.readLine()) != null; ) b.append(l).append('\n');
            }
            return b.toString();
        } catch (IOException e) {
            return "";
        }
    }

    /** Leaves the group after a session, so the next one starts clean. */
    private void part() {
        if (told != null) manager.removeGroup(channel, null);
        told = null;
    }

    private void quiet() {
        manager.stopPeerDiscovery(channel, null);
    }

    private void read(Socket s) {
        new Thread(() -> {
            try {
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                String line;
                while ((line = in.readLine()) != null) {
                    boolean on = line.equals("RESUME");
                    if (!on && !line.equals("PAUSE")) continue;
                    main.post(() -> {
                        hushed = !on;
                        if (!ready) return;
                        if (on) part();
                        run(on ? plan.resume() : plan.pause());
                    });
                }
            } catch (IOException ignored) {
                // the same as the end of the stream
            }
            main.post(this::leave);
        }).start();
    }

    private void leave() {
        plan.pause();
        part();
        if (pending != null) main.removeCallbacks(pending);
        quiet();
        try {
            vendor(new ArrayList<>(), null);
            WifiP2pWfdInfo off = new WifiP2pWfdInfo();
            off.setEnabled(false);
            call("setWfdInfo", WifiP2pWfdInfo.class, off, null);
            if (oldName != null && !oldName.isEmpty()) call("setDeviceName", String.class, oldName, null);
            if (!new File(NAME_FILE).delete()) out.println("name note kept");
        } catch (Exception ignored) {
            // leaving closes the channel, which drops the elements too
        }
        main.postDelayed(() -> System.exit(0), 1500);
    }
}
