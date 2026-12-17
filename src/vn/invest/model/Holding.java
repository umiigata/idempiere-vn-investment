package vn.invest.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;

import org.adempiere.exceptions.DBException;
import org.compiere.util.DB;
import org.compiere.util.TimeUtil;

/**
 * Trạng thái nắm giữ một mã trong một danh mục tại một ngày, dựng lại từ sổ biến động INV_Movement.
 * Giá vốn theo bình quân gia quyền sau mỗi lần nhập.
 */
public class Holding {
	public BigDecimal qty = BigDecimal.ZERO;
	/** Giá gốc, không gồm lãi trái phiếu mua kèm */
	public BigDecimal cost = BigDecimal.ZERO;
	/** Lãi dồn tích đã trả khi mua, đang nằm trong TK 121/128 */
	public BigDecimal purchased = BigDecimal.ZERO;
	/** Lãi dự thu đã ghi nhận */
	public BigDecimal accrued = BigDecimal.ZERO;
	public BigDecimal provision = BigDecimal.ZERO;
	/** Số lượng x ngày chưa ghi lãi dự thu (xóa về 0 khi dự thu hoặc nhận coupon) */
	public BigDecimal interestQtyDays = BigDecimal.ZERO;
	/** Số lượng x ngày chưa phân bổ chiết khấu/phụ trội (xóa về 0 khi chạy dự thu) */
	public BigDecimal amortQtyDays = BigDecimal.ZERO;

	public static Holding at(int portfolio, int security, Timestamp date, String trx) {
		Holding h = new Holding();
		Timestamp last = null;
		String sql = "SELECT DateAcct,MoveType,Qty,CostAmt,PurchasedInterestAmt,AccruedInterestAmt,ProvisionAmt FROM INV_Movement "
				+ "WHERE INV_Portfolio_ID=? AND INV_Security_ID=? AND DateAcct<=? ORDER BY DateAcct,INV_Movement_ID";
		try (PreparedStatement ps = DB.prepareStatement(sql, trx)) {
			ps.setInt(1, portfolio);
			ps.setInt(2, security);
			ps.setTimestamp(3, date);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					Timestamp d = rs.getTimestamp(1);
					h.passDays(last, d);
					last = d;
					String type = rs.getString(2);
					BigDecimal q = rs.getBigDecimal(3);
					if (q.signum() < 0 && h.qty.signum() > 0) {
						BigDecimal keep = h.qty.add(q);
						h.interestQtyDays = h.interestQtyDays.multiply(keep).divide(h.qty, 12, RoundingMode.HALF_UP);
						h.amortQtyDays = h.amortQtyDays.multiply(keep).divide(h.qty, 12, RoundingMode.HALF_UP);
					}
					if (MInvPeriodEnd.TYPE_Accrual.equals(type)) {
						h.interestQtyDays = BigDecimal.ZERO;
						h.amortQtyDays = BigDecimal.ZERO;
					} else if (MInvEvent.TYPE_Coupon.equals(type))
						h.interestQtyDays = BigDecimal.ZERO;
					h.qty = h.qty.add(q);
					h.cost = h.cost.add(rs.getBigDecimal(4));
					h.purchased = h.purchased.add(rs.getBigDecimal(5));
					h.accrued = h.accrued.add(rs.getBigDecimal(6));
					h.provision = h.provision.add(rs.getBigDecimal(7));
				}
			}
		} catch (java.sql.SQLException e) {
			throw new DBException(e, sql);
		}
		h.passDays(last, date);
		return h;
	}

	private void passDays(Timestamp from, Timestamp to) {
		if (from == null) return;
		BigDecimal add = qty.multiply(BigDecimal.valueOf(TimeUtil.getDaysBetween(from, to)));
		interestQtyDays = interestQtyDays.add(add);
		amortQtyDays = amortQtyDays.add(add);
	}

	/** Phần giá trị tương ứng số lượng bán; bán hết thì lấy trọn số dư để không còn lẻ. */
	public BigDecimal share(BigDecimal total, BigDecimal sellQty, int precision) {
		if (sellQty.compareTo(qty) == 0) return total;
		return total.multiply(sellQty).divide(qty, precision, RoundingMode.HALF_UP);
	}
}
