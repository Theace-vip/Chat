package vn.chatcall.util;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Địa chỉ IPv4 không loopback để hiển thị cho người tạo phòng. */
public final class Net {
    private Net() {
    }

    public static List<String> localAddresses() {
        List<String> vpn = new ArrayList<>();
        List<String> regular = new ArrayList<>();
        try {
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!network.isUp() || network.isLoopback()) {
                    continue;
                }
                String interfaceName = network.getName().toLowerCase(Locale.ROOT);
                boolean vpnLike = interfaceName.contains("tailscale")
                        || interfaceName.contains("zerotier")
                        || interfaceName.contains("wireguard")
                        || interfaceName.contains("tun")
                        || interfaceName.contains("tap")
                        || interfaceName.startsWith("wg");
                for (InetAddress address : Collections.list(network.getInetAddresses())) {
                    if (address instanceof Inet4Address && !address.isLoopbackAddress()
                            && !address.isLinkLocalAddress()) {
                        String host = address.getHostAddress();
                        List<String> target = vpnLike ? vpn : regular;
                        if (!vpn.contains(host) && !regular.contains(host)) {
                            target.add(host);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // Không đọc được danh sách giao diện mạng.
        }
        List<String> all = new ArrayList<>(vpn);
        all.addAll(regular);
        return all;
    }

    /** Ưu tiên Tailscale 100.x, rồi giao diện VPN, sau đó tới LAN. */
    public static String preferredAddress() {
        List<String> addresses = localAddresses();
        for (String address : addresses) {
            if (address.startsWith("100.")) {
                return address;
            }
        }
        return addresses.isEmpty() ? "127.0.0.1" : addresses.get(0);
    }
}
