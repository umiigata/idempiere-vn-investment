package vn.invest.test;

import java.math.BigDecimal;

import org.compiere.model.MPayment;
import org.compiere.model.MColumn;
import org.compiere.model.MRole;
import org.compiere.util.CacheMgt;
import org.compiere.util.Env;
import org.compiere.process.DocAction;
import org.compiere.util.DB;
import org.compiere.util.TimeUtil;

import vn.invest.model.*;

/** Kịch bản kiểm tra, số kỳ vọng được tính tay. Chỉ chạy trên DB bản sao. */
public class InvestTest extends DemoData {
	int pass, fail;

	void eq(String what, Object expected, Object actual) {
		boolean ok = expected instanceof BigDecimal && actual instanceof BigDecimal ? ((BigDecimal) expected).compareTo((BigDecimal) actual) == 0 : String.valueOf(expected).equals(String.valueOf(actual));
		if (ok) pass++; else fail++;
		say((ok ? "ĐẠT  " : "SAI  ") + what + (ok ? " = " + actual : ": chờ " + expected + ", được " + actual));
	}

	void rejected(String what, InvDoc d, String contains) throws Exception {
		String e = act(d, DocAction.ACTION_Complete);
		eq(what, true, e != null && e.contains(contains));
		if (e != null) say("     -> " + e);
		d.deleteEx(true);
	}

	/** Số dư Nợ - Có của chứng từ theo tài khoản */
	BigDecimal gl(InvDoc d, String acct) {
		return DB.getSQLValueBDEx(null, "SELECT COALESCE(SUM(AmtAcctDr-AmtAcctCr),0) FROM Fact_Acct WHERE AD_Table_ID=? AND Record_ID=? AND Account_ID=?", d.get_Table_ID(), d.get_ID(), ev(acct));
	}
	Holding hold(MInvPortfolio p, MInvSecurity s, int m, int day) { return Holding.at(p.get_ID(), s.get_ID(), d(m, day), null); }

	/** Phiếu đề xuất và kiểm tra tiền, trên một danh mục riêng bắt buộc có phiếu */
	void proposals() throws Exception {
		MInvPortfolio px = portfolio(trading.str("Value") + "X", "Danh mục có phiếu đề xuất", "T", "1211", trading.id("C_BPartner_ID"), trading.id("C_Charge_ID"), bank);
		px.set("IsRequireProposal", true);
		px.set("MaxAmt", n("0"));
		px.saveEx();
		MInvSecurity sx = security(stock.getValue() + "X", "Cổ phiếu có phiếu đề xuất", false, null, null);
		rejected("chặn lệnh không có phiếu đề xuất", trade(px, sx, "B", d(12, 16), d(12, 18), "1000", "20000", "0", "0", "0"), "yêu cầu phiếu đề xuất");

		int role = Env.getAD_Role_ID(ctx);
		DB.executeUpdateEx("UPDATE AD_Role SET IsCanApproveOwnDoc='N' WHERE AD_Role_ID=?", new Object[] { role }, null);
		CacheMgt.get().reset();
		MRole.getDefault(ctx, true);
		MInvProposal x = proposal(px, sx, "B", d(12, 16), d(12, 18), "10000", "21000");
		String e = act(x, DocAction.ACTION_Complete);
		eq("chặn người lập tự duyệt", true, e != null && e.contains("tự duyệt"));
		int other = DB.getSQLValueEx(null, "SELECT MIN(AD_User_ID) FROM AD_User WHERE AD_Client_ID=? AND AD_User_ID<>?", client, Env.getAD_User_ID(ctx));
		DB.executeUpdateEx("UPDATE INV_Proposal SET CreatedBy=? WHERE INV_Proposal_ID=?", new Object[] { other, x.get_ID() }, null);
		x.load(null);
		eq("cấp trên duyệt phiếu người khác lập", null, act(x, DocAction.ACTION_Complete));
		eq("phiếu đã duyệt", "CO", x.getDocStatus());
		eq("số tiền tối đa", n("210000000"), x.amt("AmtMax"));
		eq("phiếu đề xuất không ghi sổ", 0, DB.getSQLValueEx(null, "SELECT COUNT(*) FROM Fact_Acct WHERE AD_Table_ID=? AND Record_ID=?", x.get_Table_ID(), x.get_ID()));

		MInvTrade t = trade(px, sx, "B", d(12, 16), d(12, 18), "4000", "21500", "0", "0", "0");
		t.set("INV_Proposal_ID", x.get_ID());
		rejected("chặn giá mua cao hơn giá tối đa", t, "cao hơn giá tối đa");
		t = trade(px, sx, "B", d(12, 19), d(12, 23), "4000", "20000", "0", "0", "0");
		t.set("INV_Proposal_ID", x.get_ID());
		rejected("chặn phiếu hết hiệu lực", t, "không còn hiệu lực");
		t = trade(px, sx, "B", d(12, 16), d(12, 18), "6000", "20800", "93600", "0", "0");
		t.set("INV_Proposal_ID", x.get_ID());
		ok(t);
		eq("đã khớp theo phiếu", n("6000"), x.usedQty(0));
		eq("cột đã khớp trên màn hình", n("6000"), DB.getSQLValueBDEx(null, "SELECT " + MColumn.get(ctx, "INV_Proposal", "QtyUsed").getColumnSQL() + " FROM INV_Proposal WHERE INV_Proposal_ID=?", x.get_ID()));
		MInvTrade t2 = trade(px, sx, "B", d(12, 17), d(12, 21), "4001", "20900", "0", "0", "0");
		t2.set("INV_Proposal_ID", x.get_ID());
		rejected("chặn vượt khối lượng", t2, "còn được 4000");
		e = act(x, DocAction.ACTION_ReActivate);
		eq("chặn mở lại phiếu đã có lệnh khớp", true, e != null && e.contains("Đã có lệnh khớp"));

		MInvProposal big = proposal(px, sx, "B", d(12, 17), d(12, 31), "1000000", "21000");
		DB.executeUpdateEx("UPDATE INV_Proposal SET CreatedBy=? WHERE INV_Proposal_ID=?", new Object[] { other, big.get_ID() }, null);
		big.load(null);
		px.set("MaxAmt", n("200000000"));
		px.saveEx();
		e = act(big, DocAction.ACTION_Complete);
		eq("chặn duyệt phiếu vượt hạn mức", true, e != null && e.contains("vượt hạn mức danh mục: đang giữ 124800000"));
		px.set("MaxAmt", n("0"));
		px.saveEx();
		big.load(null);
		eq("duyệt phiếu lớn", null, act(big, DocAction.ACTION_Complete));
		BigDecimal cash = t.cashAvailable(bank, d(12, 17));
		t2 = trade(px, sx, "B", d(12, 17), d(12, 21), "1000000", "20000", "0", "0", "0");
		t2.set("INV_Proposal_ID", big.get_ID());
		rejected("chặn mua khi không đủ tiền", t2, "không đủ tiền");
		say("     tiền dùng được 17/12: " + cash.toBigInteger());
		eq("đóng phiếu", null, act(x, DocAction.ACTION_Close));
		t2 = trade(px, sx, "B", d(12, 17), d(12, 21), "100", "20000", "0", "0", "0");
		t2.set("INV_Proposal_ID", x.get_ID());
		rejected("chặn dùng phiếu đã đóng", t2, "đã đóng");
		DB.executeUpdateEx("UPDATE AD_Role SET IsCanApproveOwnDoc='Y' WHERE AD_Role_ID=?", new Object[] { role }, null);
		CacheMgt.get().reset();
		MRole.getDefault(ctx, true);
	}

	@Override
	protected void run() throws Exception {
		// Màn hình kiểm tra ô bắt buộc trước beforeSave: ô chỉ đọc mà trống thì người dùng không lưu được
		eq("ô bắt buộc, chỉ đọc đều có mặc định", 0, DB.getSQLValueEx(null, "SELECT COUNT(*) FROM AD_Column c JOIN AD_Table t ON t.AD_Table_ID=c.AD_Table_ID JOIN AD_Field f ON f.AD_Column_ID=c.AD_Column_ID"
				+ " WHERE t.TableName IN ('INV_Trade','INV_Event','INV_PeriodEnd','INV_Proposal') AND c.IsMandatory='Y' AND f.IsReadOnly='Y' AND COALESCE(c.DefaultValue,f.DefaultValue) IS NULL"));

		eq("nút xử lý của mỗi chứng từ gắn với quy trình của đúng bảng đó", 4, DB.getSQLValueEx(null, "SELECT COUNT(*) FROM AD_Column c JOIN AD_Table t ON t.AD_Table_ID=c.AD_Table_ID JOIN AD_Process p ON p.AD_Process_ID=c.AD_Process_ID"
				+ " JOIN AD_Workflow w ON w.AD_Workflow_ID=p.AD_Workflow_ID WHERE t.TableName IN ('INV_Trade','INV_Event','INV_PeriodEnd','INV_Proposal') AND c.ColumnName='DocAction' AND w.AD_Table_ID=t.AD_Table_ID"));
		master("T" + System.currentTimeMillis() % 100000);
		deposit(d(10, 1), "10000000000");

		// --- Cổ phiếu: 100.000 x 25.000 + 50.000 x 28.000 = 3,9 tỷ, bình quân 26.000
		MInvTrade b1 = trade(trading, stock, "B", d(10, 5), d(10, 7), "100000", "25000", "3750000", "0", "0");
		ok(b1);
		eq("mua: 1211", n("2500000000"), gl(b1, "1211"));
		eq("mua: phí vào 6356", n("3750000"), gl(b1, "6356"));
		eq("mua: phải trả 1388", n("-2503750000"), gl(b1, "1388"));
		MPayment pay = new MPayment(ctx, b1.id("C_Payment_ID"), null);
		eq("phiếu chi tự hoàn tất", "CO", pay.getDocStatus());
		eq("phiếu chi: từ tài khoản chứng khoán", bank, pay.getC_BankAccount_ID());
		eq("phiếu chi: ngày thanh toán, không phải ngày khớp", d(10, 7), pay.getDateTrx());
		eq("tiền bị giữ ngay ngày khớp", n("7496250000"), b1.cashAvailable(bank, d(10, 5)));
		eq("phiếu chi: số tiền", n("2503750000"), pay.getPayAmt());
		eq("phiếu chi: là chi", false, pay.isReceipt());
		MInvTrade b2 = trade(trading, stock, "B", d(10, 20), d(10, 22), "50000", "28000", "0", "0", "0");
		ok(b2);
		rejected("chặn mua vượt hạn mức", trade(trading, stock, "B", d(10, 21), d(10, 21), "50000", "28000", "0", "0", "0"), "hạn mức");
		rejected("chặn bán quá số lượng", trade(trading, stock, "S", d(10, 21), d(10, 21), "150001", "28000", "0", "0", "0"), "Không đủ");
		rejected("chặn chứng từ lùi ngày", trade(trading, stock, "S", d(10, 19), d(10, 19), "10", "28000", "0", "0", "0"), "sớm hơn");
		rejected("chặn cổ phiếu vào danh mục đáo hạn", trade(htm, stock, "B", d(10, 21), d(10, 21), "10", "28000", "0", "0", "0"), "chỉ nhận trái phiếu");

		MInvEvent div = event(trading, stock, "D", d(10, 26), d(11, 10), "AmtPerUnit", "1000");
		div.set("PriorAmt", n("15000000"));
		ok(div);
		eq("cổ tức: 5155", n("-135000000"), gl(div, "5155"));
		eq("cổ tức trước khi mua giảm 1211", n("-15000000"), gl(div, "1211"));
		// giá gốc còn 3.885.000.000 / 150.000 = 25.900
		MInvTrade s1 = trade(trading, stock, "S", d(11, 9), d(11, 11), "60000", "30000", "2700000", "1800000", "0");
		ok(s1);
		eq("bán lãi: giá vốn", n("1554000000"), s1.amt("CostAmt"));
		eq("bán lãi: 5154", n("-246000000"), gl(s1, "5154"));
		eq("bán lãi: phí + thuế 6356", n("4500000"), gl(s1, "6356"));
		eq("bán lãi: phải thu 1388", n("1795500000"), gl(s1, "1388"));
		MInvEvent bonus = event(trading, stock, "K", d(11, 16), d(11, 16), "RatioHeld", "7");
		bonus.set("RatioNew", n("1"));
		ok(bonus);
		eq("cổ phiếu thưởng 90.000 x 1/7 làm tròn xuống", n("12857"), bonus.amt("QtyReceived"));
		eq("cổ phiếu thưởng: không bút toán", 0, DB.getSQLValueEx(null, "SELECT COUNT(*) FROM Fact_Acct WHERE AD_Table_ID=? AND Record_ID=?", bonus.get_Table_ID(), bonus.get_ID()));
		Holding h = hold(trading, stock, 11, 16);
		eq("sau thưởng: số lượng", n("102857"), h.qty);
		eq("sau thưởng: giá gốc giữ nguyên", n("2331000000"), h.cost);

		rejected("chặn đánh giá khi chưa có giá", periodEnd(trading, "V", d(11, 30)), "chưa có giá");
		price(stock, d(11, 10), "21000");
		rejected("chặn giá quá cũ", periodEnd(trading, "V", d(11, 30)), "quá cũ");
		price(stock, d(11, 30), "21000");
		MInvPeriodEnd v1 = periodEnd(trading, "V", d(11, 30));
		ok(v1); // 2.331.000.000 - 102.857 x 21.000 = 171.003.000
		eq("trích dự phòng 2291", n("-171003000"), gl(v1, "2291"));
		eq("trích dự phòng 6355", n("171003000"), gl(v1, "6355"));
		rejected("chặn mở lại chứng từ khi có chứng từ sau", trade(trading, stock, "S", d(11, 1), d(11, 1), "1", "1", "0", "0", "0"), "sớm hơn");
		String re = act(b1, DocAction.ACTION_ReActivate);
		eq("chặn mở lại lệnh mua đầu tiên", true, re != null && re.contains("chứng từ sau"));
		MInvTrade s2 = trade(trading, stock, "S", d(12, 4), d(12, 8), "2857", "20000", "0", "0", "0");
		ok(s2); // giá vốn 2857 x 2.331.000.000/102.857 = 64.746.979,2
		BigDecimal c2 = n("2331000000").multiply(n("2857")).divide(n("102857"), 0, java.math.RoundingMode.HALF_UP);
		eq("bán lỗ: giá vốn", c2, s2.amt("CostAmt"));
		eq("bán lỗ: 6354", c2.subtract(n("57140000")), gl(s2, "6354"));
		price(stock, d(12, 10), "22500");
		MInvPeriodEnd v2 = periodEnd(trading, "V", d(12, 10));
		ok(v2);
		BigDecimal need = n("2331000000").subtract(c2).subtract(n("2250000000"));
		eq("hoàn nhập dự phòng 2291", n("171003000").subtract(need), gl(v2, "2291"));
		eq("dự phòng còn lại", need, hold(trading, stock, 12, 10).provision);
		eq("mở lại đánh giá cuối", null, act(v2, DocAction.ACTION_ReActivate));
		eq("mở lại: xóa bút toán", n("0"), gl(v2, "2291"));
		eq("mở lại: dự phòng về như cũ", n("171003000"), hold(trading, stock, 12, 10).provision);
		ok(v2);
		MInvTrade s3 = trade(trading, stock, "S", d(12, 11), d(12, 15), "100000", "23500", "0", "0", "0");
		ok(s3);
		h = hold(trading, stock, 12, 11);
		eq("bán hết: số lượng 0", n("0"), h.qty);
		eq("bán hết: giá gốc 0", n("0"), h.cost);
		MInvPeriodEnd v3 = periodEnd(trading, "V", d(12, 12));
		ok(v3);
		eq("bán hết: dự phòng hoàn nhập hết", n("0"), hold(trading, stock, 12, 12).provision);
		eq("mở lại đánh giá sau lệnh bán", null, act(v3, DocAction.ACTION_ReActivate));
		int p3 = s3.id("C_Payment_ID");
		eq("mở lại lệnh bán", null, act(s3, DocAction.ACTION_ReActivate));
		eq("phiếu thu của lệnh bán tự đảo", "RE", new MPayment(ctx, p3, null).getDocStatus());
		ok(s3);
		ok(v3);

		// --- Trái phiếu đáo hạn 31/12: 10.000 x 98.000 (chiết khấu 20tr), lãi mua kèm 5tr
		MInvTrade bb = trade(htm, bondH, "B", d(10, 15), d(10, 15), "10000", "98000", "1000000", "0", "5000000");
		ok(bb);
		eq("trái phiếu: 1282 gồm lãi mua kèm", n("985000000"), gl(bb, "1282"));
		MInvPeriodEnd a1 = periodEnd(htm, "A", d(11, 30));
		ok(a1); // 46 ngày: lãi 1 tỷ x 10% x 46/365 = 12.602.740; phân bổ 20tr x 46/77 = 11.948.052
		eq("dự thu lãi 46 ngày: 1388", n("12602740"), gl(a1, "1388"));
		eq("phân bổ chiết khấu: 1282", n("11948052"), gl(a1, "1282"));
		eq("thu nhập lãi 5156", n("-24550792"), gl(a1, "5156"));
		MInvEvent cp = event(htm, bondH, "C", d(12, 14), d(12, 14), "Amount", "0");
		ok(cp); // coupon 6 tháng = 50tr: trừ 5tr lãi mua kèm, 12.602.740 đã dự thu
		eq("coupon: tiền", n("50000000"), cp.amt("Amount"));
		eq("coupon: giảm 1282 phần trước khi mua", n("-5000000"), gl(cp, "1282"));
		eq("coupon: tất toán dự thu + phải thu 1388", n("37397260"), gl(cp, "1388"));
		eq("coupon: 5156", n("-32397260"), gl(cp, "5156"));
		rejected("chặn đáo hạn sớm", trade(htm, bondH, "M", d(12, 30), d(12, 30), "10000", "0", "0", "0", "0"), "Chưa đến ngày đáo hạn");
		MInvPeriodEnd a2 = periodEnd(htm, "A", d(12, 31));
		ok(a2); // lãi 17 ngày từ coupon; phân bổ phần chiết khấu còn lại
		eq("dự thu 17 ngày", n("4657534"), gl(a2, "1388"));
		h = hold(htm, bondH, 12, 31);
		eq("giá gốc về đúng mệnh giá", n("1000000000"), h.cost);
		MInvTrade mt = trade(htm, bondH, "M", d(12, 31), d(12, 31), "10000", "0", "0", "0", "4657534");
		ok(mt);
		eq("đáo hạn: 1282 tất toán", n("-1000000000"), gl(mt, "1282"));
		eq("đáo hạn: không lãi lỗ", n("0"), mt.amt("GainLossAmt"));
		eq("đáo hạn: tiền về", n("1004657534"), mt.amt("NetAmt"));

		// --- Trái phiếu kinh doanh mua có phụ trội, bán lỗ; số dư đầu
		bondT = security(stock.getValue() + "B", "Trái phiếu kinh doanh", true, "100000", TimeUtil.getDay(2028, 6, 30));
		MInvTrade open = trade(trading, bondT, "O", d(11, 2), d(11, 2), "1000", "102000", "0", "0", "0");
		open.set("ProvisionAmt", n("1000000"));
		open.saveEx();
		ok(open);
		eq("số dư đầu: không bút toán", 0, DB.getSQLValueEx(null, "SELECT COUNT(*) FROM Fact_Acct WHERE AD_Table_ID=? AND Record_ID=?", open.get_Table_ID(), open.get_ID()));
		eq("số dư đầu: không tạo phiếu thu chi", 0, open.id("C_Payment_ID"));
		eq("số dư đầu: dự phòng", n("1000000"), hold(trading, bondT, 11, 2).provision);

		// --- Tới ngày thanh toán thì tài khoản bù trừ về 0
		BigDecimal payGl = DB.getSQLValueBDEx(null, "SELECT COALESCE(SUM(AmtAcctDr-AmtAcctCr),0) FROM Fact_Acct WHERE AD_Table_ID=335 AND Record_ID=? AND Account_ID=?", pay.get_ID(), ev("1388"));
		eq("bù trừ 1388 của lệnh mua", n("0"), payGl.add(gl(b1, "1388")));

		// --- Phiếu thu đã đối chiếu sổ phụ: chặn mở lại; bỏ đối chiếu thì mở được, phiếu tự đảo
		int rc = mt.id("C_Payment_ID");
		DB.executeUpdateEx("UPDATE C_Payment SET IsReconciled='Y' WHERE C_Payment_ID=?", new Object[] { rc }, null);
		re = act(mt, DocAction.ACTION_ReActivate);
		eq("chặn mở lại khi phiếu thu đã đối chiếu", true, re != null && re.contains("đối chiếu"));
		DB.executeUpdateEx("UPDATE C_Payment SET IsReconciled='N' WHERE C_Payment_ID=?", new Object[] { rc }, null);
		eq("mở lại sau khi bỏ đối chiếu", null, act(mt, DocAction.ACTION_ReActivate));
		eq("phiếu thu tự đảo", "RE", new MPayment(ctx, rc, null).getDocStatus());
		ok(mt);

		proposals();

		// --- Đối chiếu sổ cái với sổ chi tiết
		for (Object[] x : new Object[][] { { trading, stock, "1211" }, { htm, bondH, "1282" } }) {
			BigDecimal g = DB.getSQLValueBDEx(null, "SELECT COALESCE(SUM(AmtAcctDr-AmtAcctCr),0) FROM Fact_Acct WHERE Account_ID=? AND M_Product_ID=?", ev((String) x[2]), ((MInvSecurity) x[1]).getM_Product_ID());
			BigDecimal m = DB.getSQLValueBDEx(null, "SELECT SUM(CostAmt+PurchasedInterestAmt) FROM INV_Movement WHERE INV_Security_ID=?", ((MInvSecurity) x[1]).get_ID());
			eq("sổ cái " + x[2] + " khớp sổ chi tiết", m, g);
		}
		eq("tổng Nợ = tổng Có của tenant", n("0"), DB.getSQLValueBDEx(null, "SELECT SUM(AmtAcctDr-AmtAcctCr) FROM Fact_Acct WHERE AD_Client_ID=?", client));
		say("KẾT QUẢ: " + pass + " đạt, " + fail + " sai");
		if (fail > 0) throw new IllegalStateException(fail + " phép kiểm tra sai");
	}
}
