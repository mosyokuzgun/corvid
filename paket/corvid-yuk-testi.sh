#!/usr/bin/env bash
# Corvid yük testi: bir sunucunun (VPS ya da kiralık sunucu) Corvid müşterilerini ne kadar
# taşıyabileceğini ölçer. Sunucuda kalıcı bir şey değiştirmez; her şey Docker konteynerlerinde
# çalışır ve --temizle ile silinir.
#
#   sudo bash corvid-yuk-testi.sh               yük testi (5-10 dakika), sonunda özet
#   sudo bash corvid-yuk-testi.sh --srt-baslat  Türkiye'den SRT yayını için alıcıyı açar
#   sudo bash corvid-yuk-testi.sh --srt-rapor   gelen SRT yayınının gecikme/kayıp ölçümü
#   sudo bash corvid-yuk-testi.sh --temizle     testin bıraktığı her şeyi siler
set -uo pipefail

IMAGE="${IMAGE:-ghcr.io/mosyokuzgun/corvid:latest}"
DIR="${DIR:-/tmp/corvid-yuk}"
LOAD=corvid-yuk
SRT=corvid-srt-test
SRT_PORT="${SRT_PORT:-6000}"
API_PORT="${API_PORT:-4599}"     # yalnızca sunucunun içinden (127.0.0.1) erişilir
SECONDS_PER_STEP="${SECONDS_PER_STEP:-20}"

say() { printf '\n>> %s\n' "$*"; }
die() { printf '\nHATA: %s\n' "$*" >&2; exit 1; }

[ "$(id -u)" = 0 ] || die "root olarak çalıştırın: sudo bash $0 $*"

need_docker() {
    if ! command -v docker >/dev/null 2>&1; then
        say "Docker yok, kuruluyor (resmi kurulum betiği)"
        curl -fsSL https://get.docker.com | sh || die "Docker kurulamadı"
    fi
    docker info >/dev/null 2>&1 || systemctl start docker 2>/dev/null || true
    docker info >/dev/null 2>&1 || die "Docker çalışmıyor"
    if ! docker image inspect "$IMAGE" >/dev/null 2>&1; then
        say "Corvid imajı indiriliyor: $IMAGE"
        docker pull "$IMAGE" || die "imaj indirilemedi"
    fi
}

public_ip() {
    curl -fs4 --max-time 5 https://api.ipify.org 2>/dev/null ||
        curl -fs4 --max-time 5 https://ifconfig.me 2>/dev/null ||
        hostname -I | awk '{print $1}'
}

# /proc/stat: toplam ve boşta geçen süre, bir de "steal" (VPS'te komşuların aldığı pay)
cpu_sample() { awk '/^cpu /{idle=$5+$6; tot=0; for(i=2;i<=NF;i++) tot+=$i; print tot, idle, $9}' /proc/stat; }
cpu_busy() { # süre(sn) -> "meşgul% steal%"
    local a b
    a=$(cpu_sample); sleep "$1"; b=$(cpu_sample)
    awk -v a="$a" -v b="$b" 'BEGIN{split(a,x," "); split(b,y," "); t=y[1]-x[1]; if(t<=0){print "0 0"; exit}
        printf "%.0f %.0f", 100*(t-(y[2]-x[2]))/t, 100*(y[3]-x[3])/t}'
}

ffmpeg_in() { docker run --rm -v "$DIR":/t --entrypoint ffmpeg "$IMAGE" -nostdin -hide_banner -loglevel error "$@"; }

# ------------------------------------------------------------------------------------------
load_test() {
    need_docker
    mkdir -p "$DIR"
    docker rm -f "$LOAD" >/dev/null 2>&1 || true
    local cores model mem region out="$DIR/ozet.txt"
    cores=$(nproc)
    model=$(awk -F: '/model name/{gsub(/^ +/,"",$2); print $2; exit}' /proc/cpuinfo)
    mem=$(awk '/MemTotal/{printf "%.1f GB", $2/1048576}' /proc/meminfo)
    region=$(curl -fs --max-time 2 http://169.254.169.254/hetzner/v1/metadata/availability-zone 2>/dev/null || echo "?")

    if [ ! -s "$DIR/klip.mp4" ]; then
        say "Deneme görüntüsü hazırlanıyor (1080p30, 6 Mbit/s, kamera kumlanmasıyla; ~1 dakika)"
        ffmpeg_in -f lavfi -i "testsrc2=s=1920x1080:r=30,noise=alls=12:allf=t+u" \
            -f lavfi -i "sine=f=440:r=48000" -t 20 -shortest \
            -c:v libx264 -preset veryfast -b:v 6M -maxrate 6M -bufsize 12M -g 60 -pix_fmt yuv420p \
            -c:a aac -b:a 128k -y /t/klip.mp4 2>/dev/null || die "deneme görüntüsü yapılamadı"
    fi

    {
        echo "===== CORVID TEST ÖZETİ (bunu Claude'a yapıştırın) ====="
        echo "Sunucu: $model | $cores vCPU | $mem | bölge: $region | $(date '+%Y-%m-%d %H:%M')"
    } > "$out"

    say "Boşta işlemci ölçülüyor"
    read -r b s <<<"$(cpu_busy 5)"
    echo "Boşta: işlemci %$b (steal %$s)" >> "$out"

    # 1) Kodlamasız iletim: Corvid'de her yayın hedefi ayrı bir FFmpeg süreci (copy)
    echo "Kodlamasız iletim (her biri 1080p 6 Mbit/s, olduğu gibi):" >> "$out"
    for n in ${RELAY_STEPS:-5 10 20 40}; do
        say "Kodlamasız iletim: $n çıkış aynı anda"
        docker run -d --name "$LOAD" -v "$DIR":/t --entrypoint sh "$IMAGE" -c "
            i=0; while [ \$i -lt $n ]; do
              ffmpeg -nostdin -hide_banner -loglevel error -re -stream_loop -1 -i /t/klip.mp4 -c copy -f flv -y /dev/null &
              i=\$((i+1)); done; wait" >/dev/null || die "test konteyneri açılamadı"
        sleep 5
        read -r b s <<<"$(cpu_busy "$SECONDS_PER_STEP")"
        docker rm -f "$LOAD" >/dev/null 2>&1
        printf '  %2d çıkış: işlemci %%%s (steal %%%s)\n' "$n" "$b" "$s" >> "$out"
        [ "$b" -ge 95 ] && break
    done

    # 2) Yazılımla kodlama (x264 veryfast): kaç tanesi gerçek zamanda yetişiyor
    encode_round() { # ad, ölçek filtresi, bit hızı, adet
        local name=$1 vf=$2 br=$3 k=$4
        rm -f "$DIR"/p_*.txt
        docker run -d --name "$LOAD" -v "$DIR":/t --entrypoint sh "$IMAGE" -c "
            i=0; while [ \$i -lt $k ]; do
              ffmpeg -nostdin -hide_banner -loglevel error -nostats -progress pipe:2 \
                -re -stream_loop -1 -i /t/klip.mp4 -t $((SECONDS_PER_STEP + 8)) $vf \
                -c:v libx264 -preset veryfast -b:v $br -maxrate $br -bufsize $br -g 60 -c:a copy -f null - \
                2>/t/p_\$i.txt &
              i=\$((i+1)); done; wait" >/dev/null || die "test konteyneri açılamadı"
        sleep 5
        read -r b s <<<"$(cpu_busy "$SECONDS_PER_STEP")"
        docker wait "$LOAD" >/dev/null 2>&1; docker rm -f "$LOAD" >/dev/null 2>&1
        local min
        # son hız değeri (FFmpeg "speed=1.00x" ya da Corvid'in FFmpeg'inde "speed":1.00 yazar)
        min=$(for f in "$DIR"/p_*.txt; do
                grep -oE '"speed":[0-9.]+|speed= *[0-9.]+' "$f" | tail -1 | grep -oE '[0-9.]+$'
              done | sort -n | head -1)
        min=${min:-0}
        printf '  %d adet %s: en yavaşı %sx gerçek zaman, işlemci %%%s (steal %%%s)\n' "$k" "$name" "$min" "$b" "$s" >> "$out"
        awk -v m="$min" 'BEGIN{exit !(m >= 0.97)}'
    }
    echo "Yazılımla kodlama (x264 veryfast; 1.00x = yetişiyor, altı = yetişmiyor):" >> "$out"
    for k in 1 2 3 4 6 8; do
        say "Yazılımla kodlama: $k adet 720p30 3 Mbit/s"
        encode_round "720p30 3M" "-vf scale=1280:720" 3M "$k" || break
    done
    for k in 1 2 3 4; do
        say "Yazılımla kodlama: $k adet 1080p30 6 Mbit/s"
        encode_round "1080p30 6M" "" 6M "$k" || break
    done
    echo "=====" >> "$out"

    say "Bitti. Özet ($out):"
    cat "$out"
    echo
    echo "Bu özeti Claude'a yapıştırın. Test dosyalarını silmek için: sudo bash $0 --temizle"
}

# ------------------------------------------------------------------------------------------
srt_start() {
    need_docker
    mkdir -p "$DIR"; chmod 700 "$DIR"
    docker rm -f "$SRT" >/dev/null 2>&1 || true
    local pass token ip
    pass=$(head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n' | head -c 20)
    token=$(head -c 12 /dev/urandom | od -An -tx1 | tr -d ' \n' | head -c 12)
    printf 'PASS=%s\nTOKEN=%s\n' "$pass" "$token" > "$DIR/srt.env"; chmod 600 "$DIR/srt.env"
    # Panel dışarı açılmaz (127.0.0.1); dışarıya yalnızca SRT'nin UDP portu açılır.
    docker run -d --name "$SRT" \
        -p "$SRT_PORT:6000/udp" -p "127.0.0.1:$API_PORT:8080" \
        -e CORE_API_AUTH_ENABLE=true -e CORE_API_AUTH_USERNAME=admin -e CORE_API_AUTH_PASSWORD="$pass" \
        -e CORE_SRT_ENABLE=true -e CORE_SRT_TOKEN="$token" -e CORE_RTMP_ENABLE=false \
        "$IMAGE" >/dev/null || die "SRT alıcısı açılamadı (port $SRT_PORT/udp kullanımda olabilir)"
    for _ in $(seq 1 30); do curl -fs -o /dev/null "http://127.0.0.1:$API_PORT/api" && break; sleep 1; done
    curl -fs -o /dev/null "http://127.0.0.1:$API_PORT/api" || die "Corvid açılmadı: docker logs $SRT"
    ip=$(public_ip)
    say "SRT alıcısı hazır."
    cat <<EOF

Telefondaki Corvid uygulamasından (Yayın yap → Nereye → elle adres):
  srt://$ip:$SRT_PORT?streamid=test.stream,mode:publish,token:$token

OBS'ten (Ayarlar → Yayın → Özel; OBS'te gecikme mikrosaniye):
  srt://$ip:$SRT_PORT?streamid=test.stream,mode:publish,token:$token&latency=500000

Yayını 3-5 dakika açık tutun (mümkünse mobil veriyle de deneyin), sonra:
  sudo bash $0 --srt-rapor

Bağlanamazsanız: Hetzner Cloud panelinde bir güvenlik duvarı (Firewall) varsa UDP $SRT_PORT'a izin verin.
EOF
    if command -v ufw >/dev/null 2>&1 && ufw status 2>/dev/null | grep -q "Status: active"; then
        echo "Sunucuda ufw açık; gerekirse:  sudo ufw allow $SRT_PORT/udp"
    fi
}

srt_report() {
    [ -f "$DIR/srt.env" ] || die "önce: sudo bash $0 --srt-baslat"
    # shellcheck disable=SC1091
    . "$DIR/srt.env"
    local tok
    tok=$(curl -fs -X POST "http://127.0.0.1:$API_PORT/api/login" -H 'content-type: application/json' \
        -d "{\"username\":\"admin\",\"password\":\"$PASS\"}" | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p')
    [ -n "$tok" ] || die "Corvid'e girilemedi (alıcı kapalı mı? sudo bash $0 --srt-baslat)"
    curl -fs -H "authorization: Bearer $tok" "http://127.0.0.1:$API_PORT/api/v3/srt" > "$DIR/srt.json" ||
        die "SRT bilgisi alınamadı"
    command -v python3 >/dev/null 2>&1 || { cat "$DIR/srt.json"; return; }
    python3 - "$DIR/srt.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
pubs = d.get("publisher", {})
conns = d.get("connections", {})
print("===== SRT TEST ÖZETİ (bunu Claude'a yapıştırın) =====")
if not pubs:
    print("Şu an gelen SRT yayını yok. Yayın açıkken tekrar çalıştırın.")
for name, cid in pubs.items():
    s = conns.get(str(cid), {}).get("stats", {})
    pk = s.get("recv_pkt", 0) or 1
    sec = s.get("timestamp_ms", 0) / 1000
    print(f"Yayın: {name.split(',')[0]}  süre: {sec/60:.1f} dk")
    print(f"  Gelen ortalama: {s.get('recv_bytes',0)*8/1e6/max(sec,1):.1f} Mbit/s")
    print(f"  Gidiş-dönüş süresi (RTT): {s.get('rtt_ms',0):.0f} ms")
    print(f"  SRT gecikmesi (anlaşılan): {s.get('recv_tsbpd_delay_ms',0)} ms")
    print(f"  Kayıp paket: {s.get('recv_loss_pkt',0)} / {pk}  (%{100*s.get('recv_loss_pkt',0)/pk:.2f}) - yeniden gönderilerek kurtarılanlar dahil")
    print(f"  Geç kalıp atılan: {s.get('recv_drop_pkt',0)}  (%{100*s.get('recv_drop_pkt',0)/pk:.2f}) - görüntüde takılma demek")
print("=====")
PY
}

cleanup() {
    say "Test konteynerleri, imaj ve dosyalar siliniyor"
    docker rm -f "$LOAD" "$SRT" >/dev/null 2>&1 || true
    docker image rm "$IMAGE" >/dev/null 2>&1 || true
    rm -rf "$DIR"
    echo "Temizlendi. (Docker'ı bu betik kurduysa kalır; kaldırmak için: sudo apt purge docker-ce)"
}

case "${1:-}" in
    "") load_test ;;
    --srt-baslat) srt_start ;;
    --srt-rapor) srt_report ;;
    --temizle) cleanup ;;
    *) die "bilinmeyen seçenek: $1  (seçenekler: --srt-baslat, --srt-rapor, --temizle)" ;;
esac
