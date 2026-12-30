# Scriptul de boot pentru TV box (TV98, firmware Oranth, Android 10)

`persist.sh` este rulat ca root de `init.oranth.rc` la fiecare pornire, din `/data/user_persist`. Merge doar pe firmware cu acest mecanism.

Ce face:
- **ADB (5555)** doar de la laptopul ales; blocat și din interiorul box-ului, ca o aplicație să nu poată cere root prin ADB.
- **Portul 14035** (serviciul audio al producătorului) blocat din rețea.
- **IP-urile malware** din `verificare-malware-amanuntita/verificare.md` blocate la ieșire.
- **`su`** acoperit cu un fișier gol, fără drepturi.
- **`/data/user_persist`** accesibil doar pentru root.

Nu e o garanție: un malware care are deja root poate scoate regulile.

## Instalare

1. Completează `LAPTOP=` cu IP-ul laptopului. Dacă rămâne gol sau greșit, ADB nu mai merge din rețea după pornire.
2. Rulează (`TV` = IP-ul box-ului):

```bash
adb connect $TV:5555 && adb root && adb connect $TV:5555
adb pull /data/user_persist/persist.sh persist-vechi.sh   # copia de siguranta, daca exista
adb push persist.sh /data/user_persist/persist.sh
adb shell 'chown root:root /data/user_persist/persist.sh; chmod 0700 /data/user_persist/persist.sh; sync'
adb unroot
adb reboot
```

Test temporar, înainte de instalare: `sh persist.sh firewall` pune regulile, `sh persist.sh scoate` le scoate. O repornire le șterge și ea.

Verificare: `adb shell logcat -d -s tvbox` trebuie să arate `mod: 0; reguli: 2/2/16` (numărul de reguli IPv4, IPv6 și de ieșire).

AdGuard DNS se pune separat:

```bash
adb shell settings put global private_dns_specifier dns.adguard-dns.com
adb shell settings put global private_dns_mode hostname
```

## Anulare

- **Tot:** ADB pornit din Setări, apoi `adb root`, `adb shell rm /data/user_persist/persist.sh`, `adb unroot`, repornire.
- **Doar firewall-ul, până la repornire:** `adb root`, apoi `adb shell sh /data/user_persist/persist.sh scoate`.
- **AdGuard:** `adb shell settings delete global private_dns_mode` și `adb shell settings delete global private_dns_specifier`.
- **Fără laptop:** DNS-ul se schimbă din Setări, la rețea, dacă meniul are „DNS privat”.

Dacă laptopul primește alt IP, ADB e refuzat chiar și cu depanarea pornită. Pune-i manual IP-ul din script, intră, apoi corectează `LAPTOP=`.

O resetare din fabrică șterge scriptul, deci și protecția.
La final, oprește depanarea USB din Setări și verifică după o repornire că a rămas oprită.
