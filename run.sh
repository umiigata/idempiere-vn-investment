#!/bin/bash
# Cài plugin quản lý cổ phiếu, trái phiếu vào iDempiere 14. Đọc README.md và SAO LƯU DATABASE trước.
#
#   ./run.sh cai  <database> "<tenant>"    tạo bảng, cửa sổ, loại chứng từ và quyền cho một tenant (chạy lại được)
#   ./run.sh gan                           đóng gói và gắn plugin vào server ở IDEMPIERE_HOME
#   ./run.sh go                            gỡ plugin khỏi server; bảng và dữ liệu vẫn còn trong database
#   ./run.sh build                         chỉ đóng gói vào dist/
#
# Ba lệnh cai, gan, go phải chạy khi server ĐANG DỪNG.
# Biến môi trường: IDEMPIERE_HOME (bắt buộc), JAVA_HOME (JDK 17 trở lên).
set -euo pipefail
huong_dan() { sed -n '2,10s/^# \{0,1\}//p' "$0"; exit 1; }
loi() { echo "LỖI: $*" >&2; exit 1; }
[ $# -ge 1 ] || huong_dan
VIEC="$1"; shift
case "$VIEC" in cai|gan|go|build|tenant|test|demo) ;; *) huong_dan ;; esac
HERE="$(cd "$(dirname "$0")" && pwd)"; TEN=vn.invest; BAN="$(sed -n 's/^Bundle-Version: *//p' "$HERE/META-INF/MANIFEST.MF" | tr -d '\r')"; JAR="${TEN}_$BAN.jar"
[ -n "${IDEMPIERE_HOME:-}" ] || loi "chưa đặt IDEMPIERE_HOME (thư mục có idempiere.properties và plugins/)"
S="$(cd "$IDEMPIERE_HOME" && pwd)"
[ -f "$S/idempiere.properties" ] && [ -d "$S/plugins" ] || loi "$S không phải thư mục cài iDempiere"
BI="$S/configuration/org.eclipse.equinox.simpleconfigurator/bundles.info"
J="${JAVA_HOME:+$JAVA_HOME/bin/}"
command -v "${J}javac" >/dev/null || loi "cần JDK 17 trở lên (đặt JAVA_HOME)"
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT

phai_dung() { ! pgrep -f "$S/plugins/org.eclipse.equinox.launcher_" >/dev/null || loi "server ở $S đang chạy, hãy dừng trước"; }
# vn.demo.invest là tên plugin này trước khi công bố
bo_dong_cu() { grep -vE '^(vn\.invest|vn\.demo\.invest),' "$1" || true; }
dong_goi() { # $1 = jar, $2 = thư mục có plugin.xml, còn lại là thư mục mã nguồn
  local jar="$1" px="$2"; shift 2
  mkdir -p "$W/classes"
  find "$@" -name '*.java' > "$W/nguon"
  "${J}javac" --release 17 -nowarn -encoding UTF-8 -d "$W/classes" -cp "$(ls "$S"/plugins/*.jar | grep -vE '/vn\.(demo\.)?invest_' | tr '\n' ':')" "@$W/nguon"
  "${J}jar" cfm "$jar" "$HERE/META-INF/MANIFEST.MF" -C "$W/classes" . -C "$HERE" OSGI-INF -C "$HERE" LICENSE -C "$px" plugin.xml
}

case "$VIEC" in
  build) mkdir -p "$HERE/dist"; dong_goi "$HERE/dist/$JAR" "$HERE" "$HERE/src"; echo "Đã đóng gói dist/$JAR"; exit ;;
  gan) phai_dung
    mkdir -p "$HERE/dist"; dong_goi "$HERE/dist/$JAR" "$HERE" "$HERE/src"
    [ -f "$BI.truoc-vn-invest" ] || cp "$BI" "$BI.truoc-vn-invest"
    cp "$HERE/dist/$JAR" "$S/plugins/"
    { bo_dong_cu "$BI"; echo "$TEN,$BAN,plugins/$JAR,4,true"; } > "$W/bundles.info"; cp "$W/bundles.info" "$BI"
    echo "Đã gắn plugin. Bật lại server để dùng."; exit ;;
  go) phai_dung
    bo_dong_cu "$BI" > "$W/bundles.info"; cp "$W/bundles.info" "$BI"; rm -f "$S"/plugins/vn.invest_*.jar
    echo "Đã gỡ plugin. Bảng INV_* và dữ liệu vẫn còn trong database."; exit ;;
esac

[ $# -ge 2 ] || huong_dan
DB="$1" TENANT="$2"
[[ "$DB" =~ ^[A-Za-z0-9_]+$ ]] || loi "tên database không hợp lệ: $DB"
if [ "$VIEC" = cai ]; then
  APP=install
  # Bản thử trên database khác thì không cần dừng server
  if grep -q "DBname\\\\=$DB," "$S/idempiere.properties"; then phai_dung; fi
else
  APP="$VIEC"; [[ "$DB" == *_test ]] || loi "$VIEC chỉ chạy trên database có tên kết thúc bằng _test"
fi

# Chạy một bản iDempiere tạm, không mở cổng web, trỏ vào database đã chọn
dong_goi "$W/invest.jar" "$HERE/test" "$HERE/src" "$HERE/test/src"
C="$W/conf/org.eclipse.equinox.simpleconfigurator"; mkdir -p "$C"
bo_dong_cu "$BI" | sed "s#,plugins/#,file:$S/plugins/#" > "$C/bundles.info"
echo "$TEN,$BAN,file:$W/invest.jar,4,true" >> "$C/bundles.info"
OSGI=("$S"/plugins/org.eclipse.osgi_*.jar); LAUNCHER=("$S"/plugins/org.eclipse.equinox.launcher_1.*.jar)
sed -e "s#reference\\\\:file\\\\:#reference\\\\:file\\\\:$S/plugins/#g" -e "s#^osgi.framework=.*#osgi.framework=file\\\\:${OSGI[0]}#" \
  -e "/^eclipse.application=/d;/^osgi.instance.area/d;/^eclipse.p2/d" -e "s/^osgi.noShutdown=.*/osgi.noShutdown=false/" "$S/configuration/config.ini" > "$W/conf/config.ini"
# cascaded=false: nếu không, Equinox nạp lại jar đã gắn trên server thay cho jar vừa biên dịch
echo "osgi.configuration.cascaded=false" >> "$W/conf/config.ini"
sed "s/DBname\\\\=[A-Za-z0-9_]*/DBname\\\\=$DB/" "$S/idempiere.properties" > "$W/idempiere.properties"
cd "$S"
"${J}java" -Dosgi.compatibility.bootdelegation=true -Djava.awt.headless=true -DIDEMPIERE_HOME="$S" -DPropertyFile="$W/idempiere.properties" \
  -Dinv.db="$DB" -Dinv.tenant="$TENANT" -Dinv.accounts="$HERE/test/tai-khoan.csv" -jar "${LAUNCHER[0]}" \
  -configuration "$W/conf" -data "$W/ws" -application "$TEN.$APP" -consoleLog > "$W/log" 2>&1 || true
if grep -q '^\[INVEST\] HOAN TAT' "$W/log"; then grep '^\[INVEST\]' "$W/log"
else { grep '^\[INVEST\]' "$W/log" || true; tail -60 "$W/log"; } >&2; loi "chưa hoàn tất, xem thông báo ở trên"; fi
