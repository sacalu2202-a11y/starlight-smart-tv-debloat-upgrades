#!/system/bin/sh
# Rulat ca root de init la fiecare pornire (init.oranth.rc). Pune firewall-ul, inchide folderul asta si blocheaza su.
# Anulare: vezi CITESTE.md.
P=/data/user_persist
LAPTOP=   # IP-ul laptopului care are voie pe ADB (rezervat in router). Gol = ADB blocat pentru toti
RELE="103.66.180.185 117.55.199.204 117.55.199.29 128.14.145.212 173.255.212.243 207.166.167.126 38.247.81.106 43.102.213.248 43.102.26.33 43.134.232.68 43.173.108.46 43.173.114.199 47.251.105.207 47.251.5.25 47.251.54.180 8.46.58.171 "

chown root:root $P $P/persist.sh; chmod 0700 $P $P/persist.sh

scoate_firewall() {
  for T in iptables ip6tables; do
    for C in IN OUT; do
      while $T -w -D ${C}PUT -j TVBOX_$C 2>/dev/null; do :; done
      $T -w -F TVBOX_$C 2>/dev/null; $T -w -X TVBOX_$C 2>/dev/null
    done
  done
}
pune_firewall() {
  scoate_firewall
  for T in iptables ip6tables; do $T -w -N TVBOX_IN; $T -w -N TVBOX_OUT; done
  # ADB: doar laptopul, niciodata din interiorul box-ului
  [ -n "$LAPTOP" ] && iptables -w -A TVBOX_IN ! -i lo -p tcp --dport 5555 -s $LAPTOP -j RETURN
  for T in iptables ip6tables; do
    $T -w -A TVBOX_IN -p tcp --dport 5555 -j DROP
    $T -w -A TVBOX_IN ! -i lo -p tcp --dport 14035 -j DROP
  done
  for IP in $RELE; do iptables -w -A TVBOX_OUT -d $IP -j REJECT; done
  for T in iptables ip6tables; do
    $T -w -I INPUT -j TVBOX_IN; $T -w -I OUTPUT -j TVBOX_OUT
  done
}
case "$1" in
  scoate) scoate_firewall; exit 0;;
  firewall) pune_firewall; exit 0;;
esac
pune_firewall

F="reguli: $(iptables -w -S TVBOX_IN | grep -c DROP)/$(ip6tables -w -S TVBOX_IN | grep -c DROP)/$(iptables -w -S TVBOX_OUT | grep -c REJECT)"
rm -f $P/stare
rm -rf $P/gol; : > $P/gol; chown root:root $P/gol; chmod 0000 $P/gol
mount -o bind $P/gol /system/xbin/su
Z=$(pidof zygote)
S="init: $(grep -c /system/xbin/su /proc/1/mountinfo) zygote: $(grep -c /system/xbin/su /proc/${Z%% *}/mountinfo) mod: $(stat -c %a /system/xbin/su); $F"
echo "$S" > $P/stare; log -t tvbox "$S"
