# Aegis Shield

Aegis Shield is an experimental Android DNS filtering and notification analysis application. It is not yet a production security product. Do not rely on it as the sole protection for sensitive devices or communications.

## Build

The project targets API 35 with a minimum of API 26 and uses JDK 17. With Android SDK platform 35 and build tools 35.0.0 installed, run:

```sh
./gradlew testDebugUnitTest assembleDebug
```

GitHub Actions runs these commands on pushes and pull requests and uploads the debug APK when they succeed. Compatibility with Android versions newer than API 35, including Android 17, requires device testing; it is not guaranteed by the compile target.

## Operation

Enable DNS protection on the home screen and approve Android's VPN prompt. In Settings, enable Advanced mode to add blocked domains and view recent events. Blocked and allowed domain rules match the domain and its subdomains; allow rules take priority over blocks. A small starter blocklist is bundled and loaded locally. Advanced mode also accepts up to 32 RE2/J domain patterns, each at most 128 characters; patterns must match the entire normalized domain and counted repetitions are not accepted. The starter entries are selected from the [AdAway list in StevenBlack/hosts](https://github.com/StevenBlack/hosts/tree/master/data/adaway.org); review and update them as upstream lists change. Excluded app package names take effect after restarting protection. Notification scanning requires the separate notification-access permission. Android notification permission is also needed to display alerts on Android 13 and later.

The VPN routes only traffic addressed to its virtual DNS endpoint. Other traffic is not sent through a remote VPN server. For allowed queries, DNS packets are forwarded to an IPv4 DNS server obtained from the active physical network, so DNS resolution is not offline and the network's DNS provider can see those queries. The app does not configure a third-party DNS provider. The selected network and upstream DNS are fixed until protection is restarted; network changes can interrupt resolution.

## Limitations and privacy

* Filtering covers unfragmented IPv4 UDP queries sent to the VPN's virtual DNS server. DNS over HTTPS, DNS over TLS, direct IP connections, applications using their own resolvers, IPv6 DNS traffic, and TCP DNS can bypass filtering or fail. Private DNS may interfere with operation. The VPN must not be used as a guarantee that all DNS is filtered.
* The compressed radix tries use fixed-size primitive arrays (about 1.6 MiB per trie) and reject entries that exceed their capacity. This bounds their backing arrays, not the entire process heap; actual peak heap usage and large-scale rule sets have not been profiled. Regex matching uses the non-backtracking RE2/J engine with pattern count and length limits.
* Notification heuristics are deterministic and can miss scams or flag legitimate messages. They do not contact a server. Scanning depends on notification content exposed by Android and does not inspect all messages or links. The share action sends a generic text warning, not the original notification or an image.
* Blocked domains and flagged URL hostnames are stored as events in a SQLCipher-encrypted Room database. Notification bodies and URL query strings are not stored. Events currently have no automatic retention limit. App backup is disabled; uninstalling the app removes its data. Encryption keys are wrapped using Android Keystore.
* The blocked-request and flagged-link counts come from recorded events. Saved bandwidth is an illustrative estimate of 10 KiB per blocked request, computed from the persisted blocked-event count; it is not measured traffic and may differ substantially from actual savings. The counts do not represent all network activity.
* After reboot the app attempts to restart protection if it was enabled and VPN consent remains valid. If startup is denied or fails, it attempts to post a reminder. Restart is subject to Android foreground-service restrictions, user consent, notification permissions, OEM policies, and device state; it is not guaranteed. Manufacturer settings links are best-effort and vary by device.
* The implementation has not undergone a security audit, device compatibility testing, or resource profiling. Foreground-service restrictions, VPN behavior, and OEM settings differ across releases and devices.

The application requests Internet access to forward DNS queries, network state access to find the network DNS server, VPN approval to create a local interface, and optional notification access to scan notifications. It does not upload notification content to an application server.
