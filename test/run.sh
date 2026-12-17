#!/bin/bash
# Kiểm tra trọn vẹn trên một database thử: tạo tenant, cài, chạy kịch bản đầu tư, cài lại, cài cho tenant thứ hai.
#   test/run.sh <database kết thúc bằng _test>
# Database phải là bản iDempiere 14 sạch, ví dụ: createdb vninvest_test && pg_restore --no-owner -d vninvest_test <bản sao lưu>
set -euo pipefail
cd "$(dirname "$0")/.."
DB="${1:?Cách dùng: test/run.sh <database>_test}"; T="Công ty Mẫu"
[[ "$DB" == *_test ]] || { echo "Tên database phải kết thúc bằng _test"; exit 1; }
export PGHOST="${PGHOST:-localhost}" PGUSER="${PGUSER:-adempiere}"
sql() { psql -d "$DB" -XAtq -c "SET search_path=adempiere" -c "$1"; }
bang() { [ "$2" = "$3" ] && echo "ĐẠT  $1" || { echo "SAI  $1: chờ $3, được $2"; exit 1; }; }
quyen() { sql "SELECT (SELECT COUNT(*) FROM ad_window_access a JOIN ad_window w USING (ad_window_id) JOIN ad_role r USING (ad_role_id) WHERE w.entitytype='INVEST' AND r.ad_client_id=$1)
  || '/' || (SELECT COUNT(*) FROM ad_process_access a JOIN ad_process p USING (ad_process_id) JOIN ad_role r USING (ad_role_id) WHERE p.entitytype='INVEST' AND r.ad_client_id=$1)
  || '/' || (SELECT COUNT(*) FROM ad_workflow_access a JOIN ad_workflow w USING (ad_workflow_id) JOIN ad_role r USING (ad_role_id) WHERE w.entitytype='INVEST' AND r.ad_client_id=$1)"; }
vai_tro() { sql "SELECT COUNT(*) FROM ad_role WHERE ad_client_id=$1 AND isactive='Y' AND ismanual='N'"; }
./run.sh tenant "$DB" "$T"; ID="$(sql "SELECT ad_client_id FROM ad_client WHERE name='$T'")"
./run.sh cai "$DB" "$T"
n="$(vai_tro "$ID")"; mong="$((5 * n))/$((3 * n))/$((3 * n))"
bang "tenant đang cài có đủ quyền" "$(quyen "$ID")" "$mong"
bang "tenant khác không tự có quyền" "$(quyen 11)" "0/0/0"
./run.sh test "$DB" "$T"
echo "== Cài lại: không sinh trùng"
dem="SELECT (SELECT COUNT(*) FROM ad_table) || '/' || (SELECT COUNT(*) FROM ad_column) || '/' || (SELECT COUNT(*) FROM ad_field) || '/' || (SELECT COUNT(*) FROM ad_menu) || '/' || (SELECT COUNT(*) FROM c_doctype) || '/' || (SELECT COUNT(*) FROM c_periodcontrol) || '/' || (SELECT COUNT(*) FROM inv_movement)"
truoc="$(sql "$dem")"; ./run.sh cai "$DB" "$T"; bang "số bản ghi giữ nguyên" "$(sql "$dem")" "$truoc"
echo "== Cài cho tenant thứ hai: tenant thứ nhất không mất quyền"
./run.sh cai "$DB" GardenWorld
bang "tenant thứ nhất còn đủ quyền" "$(quyen "$ID")" "$mong"
n="$(vai_tro 11)"; bang "tenant thứ hai có đủ quyền" "$(quyen 11)" "$((5 * n))/$((3 * n))/$((3 * n))"
if ./run.sh cai "$DB" "Không có tenant này" >/dev/null 2>&1; then echo "SAI  phải báo lỗi khi sai tên tenant"; exit 1; fi
echo "TẤT CẢ ĐẠT"
