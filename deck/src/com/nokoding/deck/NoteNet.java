package com.nokoding.deck;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;

/** 2.23: the box's own address for the pairing screen, and the _visorlink._tcp announcement so the phone can find the TV. */
final class NoteNet {
    private NoteNet() {}

    static final String SERVICE_TYPE = "_visorlink._tcp.";

    /** The box's private IPv4 address as text, or "" when it has none. */
    static String address(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm == null ? null : cm.getActiveNetwork();
            LinkProperties lp = n == null ? null : cm.getLinkProperties(n);
            if (lp != null) {
                for (LinkAddress la : lp.getLinkAddresses()) {
                    InetAddress a = la.getAddress();
                    if (a instanceof Inet4Address && NoteLink.privateAddress(a.getAddress())) return a.getHostAddress();
                }
            }
        } catch (Throwable ignored) {}
        try {
            Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces();
            while (e != null && e.hasMoreElements()) {
                NetworkInterface ni = e.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> as = ni.getInetAddresses();
                while (as.hasMoreElements()) {
                    InetAddress a = as.nextElement();
                    if (a instanceof Inet4Address && NoteLink.privateAddress(a.getAddress())) return a.getHostAddress();
                }
            }
        } catch (Throwable ignored) {}
        return "";
    }

    /**
     * Announces the receiver. Best effort: a failure only means the phone's FIND TV list will not show this TV.
     * 2.29: every start makes a fresh listener (NsdManager refuses a listener that is still in use), restart() is stop then start
     * after a short wait so the old name is gone first, and the answers are written to the LINK LOG.
     */
    static final class Announce {
        private final Context ctx;
        private final NsdManager nsd;
        private NsdManager.RegistrationListener cur;

        Announce(Context c) {
            ctx = c;
            NsdManager m = null;
            try { m = (NsdManager) c.getSystemService(Context.NSD_SERVICE); } catch (Throwable ignored) {}
            nsd = m;
        }

        synchronized boolean on() { return cur != null; }

        synchronized void start(int port) {
            if (nsd == null || cur != null) return;
            final NsdManager.RegistrationListener l = new NsdManager.RegistrationListener() {
                @Override public void onRegistrationFailed(NsdServiceInfo i, int code) {
                    synchronized (Announce.this) { if (cur == this) cur = null; }
                    LinkLog.get(ctx).add(LinkLogFmt.K_NET, "FIND TV ANNOUNCEMENT FAILED, ERROR " + code);
                }
                @Override public void onUnregistrationFailed(NsdServiceInfo i, int code) {}
                @Override public void onServiceRegistered(NsdServiceInfo i) {
                    LinkLog.get(ctx).add(LinkLogFmt.K_NET, "FIND TV ANNOUNCED AS " + LinkLogRing.clean(i == null ? "" : i.getServiceName()));
                }
                @Override public void onServiceUnregistered(NsdServiceInfo i) {}
            };
            try {
                NsdServiceInfo info = new NsdServiceInfo();
                info.setServiceName("Visor TV");
                info.setServiceType(SERVICE_TYPE);
                info.setPort(port);
                nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l);
                cur = l;
            } catch (Throwable t) {
                cur = null;
            }
        }

        synchronized void stop() {
            NsdManager.RegistrationListener l = cur;
            cur = null;
            if (nsd == null || l == null) return;
            try { nsd.unregisterService(l); } catch (Throwable ignored) {}
        }
    }
}
