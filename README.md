# iDempiere Vietnam Investment

Plugin quản lý **cổ phiếu và trái phiếu** của doanh nghiệp trên **iDempiere 14**: mua, bán, đáo hạn, cổ tức, cổ phiếu thưởng, lãi trái phiếu, dự thu lãi, dự phòng giảm giá, và tự ghi sổ kế toán.

> **English summary:** Securities portfolio plugin for iDempiere 14 on PostgreSQL. Tracks shares and bonds held by a company (purchases, sales, maturities, dividends, bonus shares, coupons), keeps moving-average cost, calculates impairment provisions, accrued interest and discount amortisation, and posts to the general ledger following Vietnamese practice (Circular 99/2025/TT-BTC). User interface and messages are in Vietnamese. It does not place orders or connect to brokers. **Beta: have a chief accountant review the posting rules before use.**

> **Bản thử nghiệm.** Quy tắc hạch toán chưa được kế toán trưởng hay kiểm toán xác nhận. Đọc [Quy tắc cần duyệt](#quy-tắc-cần-duyệt) và [Giới hạn](#giới-hạn) trước khi dùng thật.
>
> Plugin chỉ **ghi nhận và hạch toán**. Nó không đặt lệnh, không kết nối công ty chứng khoán và không đưa ra lời khuyên đầu tư.

![Danh mục đầu tư và mã đang nắm giữ](docs/img/danh-muc.png)

## Làm được gì

| Cửa sổ (menu "Đầu tư tài chính") | Dùng để |
|---|---|
| Danh mục đầu tư | Phân loại, hạn mức, công ty chứng khoán, tài khoản kế toán. Xem mã đang giữ và sổ biến động |
| Mã chứng khoán và giá | Khai mã, thông tin trái phiếu, nhập giá đóng cửa |
| Giao dịch đầu tư | Mua, bán, đáo hạn, số dư đầu |
| Sự kiện quyền chứng khoán | Cổ tức tiền, cổ phiếu thưởng, lãi trái phiếu (coupon) |
| Đánh giá và dự thu cuối kỳ | Trích và hoàn nhập dự phòng; dự thu lãi và phân bổ chiết khấu, phụ trội |

Các việc plugin chặn:

- bán quá số lượng đang giữ, mua vượt hạn mức danh mục;
- ghi chứng từ có ngày sớm hơn biến động cuối của mã đó, vì giá vốn phía sau sẽ sai;
- mở lại chứng từ khi còn chứng từ sau của cùng mã, hoặc khi phiếu thu, chi đã hoàn tất;
- tính dự phòng bằng giá cũ hơn 10 ngày;
- đưa cổ phiếu vào danh mục nắm giữ đến ngày đáo hạn.

## Cài đặt

Cần: iDempiere 14, PostgreSQL, JDK 17 trở lên, Bash. Mới thử trên macOS với PostgreSQL 18 và JDK 21; chưa thử trên Linux, Windows. **Không chạy trên Oracle.**

**Sao lưu database và dừng server trước.** Người đang dùng web sẽ bị ngắt phiên.

```bash
export IDEMPIERE_HOME=/duong/dan/idempiere-server
```

1. Tạo bảng, cửa sổ, loại chứng từ và quyền. `idempiere` là tên database, `"Tên tenant"` phải gõ đúng như trong hệ thống:

```bash
./run.sh cai idempiere "Tên tenant"
```

2. Gắn plugin vào server:

```bash
./run.sh gan
```

3. Bật lại server, đăng xuất rồi đăng nhập lại.

| Việc | Cách làm |
|---|---|
| Dùng cho thêm một tenant | Dừng server, chạy lại bước 1 với tên tenant đó. Quyền của tenant đã cài được giữ nguyên |
| Cập nhật bản mới | Làm lại đủ ba bước cho từng tenant |
| Gỡ | Dừng server, chạy `./run.sh go`. Bảng `INV_*` và dữ liệu vẫn còn; muốn gỡ hẳn thì khôi phục bản sao lưu |

Lệnh `cai` chỉ cấp quyền cho vai trò **tự động** của tenant được nêu. Vai trò phân quyền thủ công phải được cấp riêng. Nếu sau này bạn chạy "Role Access Update" cho tenant khác, iDempiere có thể cấp quyền cho cả tenant đó.

## Khai báo trước khi dùng

1. **Đối tác**: công ty chứng khoán, là khách hàng và nhà cung cấp, có địa chỉ.
2. **Khoản mục (Charge)** để bù trừ tiền với công ty chứng khoán, ví dụ ghi vào tài khoản 1388.
3. **Danh mục đầu tư**: chọn phân loại, hạn mức, tài khoản ngân hàng, khoản bù trừ ở trên và chín tài khoản kế toán.
4. **Mã chứng khoán và giá**. Nên gắn mỗi mã với một Sản phẩm loại chi phí, để tra sổ cái theo từng mã.
5. Đang giữ sẵn chứng khoán thì lập giao dịch loại **Số dư đầu**: có số lượng và giá vốn, không ghi sổ cái vì số tiền đã nằm trên sổ.

Gợi ý tài khoản, theo hệ thống tài khoản của [idempiere-vn-accounting](https://github.com/umiigata/idempiere-vn-accounting):

| Ô trên Danh mục | Kinh doanh | Nắm giữ đến đáo hạn |
|---|---|---|
| TK chứng khoán | 1211 cổ phiếu, 1212 trái phiếu | 1282 |
| TK phí, thuế giao dịch | 6356 | 6356 |
| TK lãi bán / lỗ bán | 5154 / 6354 | 5154 / 6354 |
| TK cổ tức / lãi trái phiếu | 5155 / 5156 | 5155 / 5156 |
| TK lãi dự thu | 1388 | 1388 |
| TK dự phòng / chi phí dự phòng | 2291 / 6355 | không dùng |

Các số 515x và 635x là tài khoản bổ sung, không có trong Phụ lục II của Thông tư. Hệ thống tài khoản khác cũng dùng được.

## Hạch toán

"BT" là tài khoản bù trừ với công ty chứng khoán.

| Nghiệp vụ | Bút toán |
|---|---|
| Mua | Nợ 121/128 (giá và lãi mua kèm), Nợ 635 (phí) / Có BT |
| Bán có lãi | Nợ BT, Nợ 635 (phí, thuế) / Có 121 (giá vốn), Có 138 (lãi đã dự thu), Có 515 |
| Bán lỗ | Như trên, phần lỗ ghi Nợ 635 |
| Cổ tức tiền | Nợ BT / Có 515; phần của giai đoạn trước khi mua ghi Có 121 |
| Cổ phiếu thưởng | Không bút toán, chỉ tăng số lượng |
| Lãi trái phiếu (coupon) | Nợ BT / Có 121/128 (lãi mua kèm), Có 138 (đã dự thu), Có 515 |
| Dự phòng | Nợ 635 / Có 2291, hoặc ngược lại khi hoàn nhập |
| Dự thu lãi, phân bổ chiết khấu | Nợ 138, Nợ 128 / Có 515 |
| Số dư đầu | Không bút toán |

Mỗi chứng từ có tiền tạo một **phiếu thu hoặc chi ở trạng thái nháp**. Hoàn tất phiếu khi tiền thực về thì tài khoản bù trừ về 0.

![Một lệnh bán đã hoàn tất và ghi sổ](docs/img/giao-dich.png)

## Quy tắc cần duyệt

Quy tắc lấy từ các bài viết trích Phụ lục II Thông tư 99/2025/TT-BTC, **chưa đối chiếu văn bản gốc**: phí mua ghi 635, ghi nhận theo ngày khớp lệnh, giá vốn bình quân gia quyền, cổ phiếu thưởng chỉ theo dõi số lượng, lãi trước khi mua ghi giảm giá gốc, hoàn nhập ghi giảm 635, không chuyển qua lại giữa 121 và 128, phân bổ chiết khấu theo đường thẳng.

Những điểm nguồn không nói rõ, tác giả tự chọn. **Kế toán trưởng cần duyệt:**

- Bình quân tính lại sau mỗi lần nhập, không phải bình quân cuối kỳ.
- Dự phòng tính riêng từng mã, không bù trừ lãi mã này với lỗ mã kia.
- Khi bán, dự phòng chưa động tới; chứng từ đánh giá cuối kỳ mới hoàn nhập.
- Lãi trái phiếu theo số ngày thực tế/365; coupon theo số tháng/12.
- Lãi mua kèm của trái phiếu nắm giữ đến đáo hạn xử lý giống chứng khoán kinh doanh.
- Thuế bán chứng khoán ghi chung tài khoản phí 635.

## Giới hạn

- Chưa có: tự lấy giá thị trường, quyền mua, hoán đổi cổ phiếu, chứng khoán ngoại tệ, lãi suất thực, lãi suất thả nổi, dự phòng 2292 cho trái phiếu đáo hạn, phê duyệt nhiều cấp, báo cáo in.
- Mọi số tiền tính theo đồng tiền kế toán của tenant. Mới kiểm tra với VND.
- Tên cửa sổ, ô nhập và thông báo chỉ có tiếng Việt.
- Các bảng có tiền tố `INV_`, dùng chung cho mọi tenant trong database. Kiểm tra trước nếu bạn có plugin khác dùng tiền tố này.

## Dùng cùng idempiere-vn-accounting

Không bắt buộc. Nếu database có cả hai, báo cáo tài chính B01, B03, B09 của [idempiere-vn-accounting](https://github.com/umiigata/idempiere-vn-accounting) sẽ đọc thêm dữ liệu của plugin này, ví dụ ngày đáo hạn trái phiếu và dòng tiền mua bán chứng khoán.

## Phát triển và kiểm tra

```bash
createdb vninvest_test
pg_restore --no-owner -d vninvest_test ban-sao-luu-idempiere-14-sach.dump
test/run.sh vninvest_test
```

Tập lệnh tạo một tenant mẫu, cài plugin, chạy kịch bản 66 phép so sánh với số tính tay, rồi thử cài lại và cài cho tenant thứ hai (GardenWorld). Chỉ chạy được trên database có tên kết thúc bằng `_test`. Cần `psql` trong PATH.

| Thư mục | Nội dung |
|---|---|
| `src/vn/invest/model` | Quy tắc nghiệp vụ, giá vốn |
| `src/vn/invest/acct` | Ghi sổ cái |
| `src/vn/invest/install` | Tạo bảng, cửa sổ, quyền |
| `test` | Tenant mẫu và kịch bản kiểm tra |

Thuộc tính `gaap="*"` và `service.ranking` trong `OSGI-INF` là bắt buộc: thiếu chúng, máy kế toán báo "Doc Class invalid".

## Đóng góp

Cần nhất là kế toán soát [quy tắc hạch toán](#quy-tắc-cần-duyệt) và đối chiếu với văn bản gốc. Khi báo lỗi, hãy nêu nghiệp vụ, bút toán và điều khoản liên quan; **đừng gửi số liệu thật của doanh nghiệp**.

## Giấy phép

[GNU GPL v2](LICENSE), cùng giấy phép với iDempiere. Phần mềm được cung cấp nguyên trạng, không bảo hành; người lập và ký báo cáo chịu trách nhiệm về số liệu.
