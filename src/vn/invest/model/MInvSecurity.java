package vn.invest.model;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.Properties;

import org.compiere.util.DB;

/** Mã chứng khoán: cổ phiếu hoặc trái phiếu. */
public class MInvSecurity extends InvPO {
	private static final long serialVersionUID = 1L;
	public static final String Table_Name = "INV_Security";
	public static final String TYPE_Stock = "S", TYPE_Bond = "B";

	public MInvSecurity(Properties ctx, int id, String trx) { super(ctx, id, trx); }
	public MInvSecurity(Properties ctx, ResultSet rs, String trx) { super(ctx, rs, trx); }
	@Override protected String tableName() { return Table_Name; }

	public boolean isBond() { return TYPE_Bond.equals(str("SecurityType")); }
	public String getValue() { return str("Value"); }
	public int getM_Product_ID() { return id("M_Product_ID"); }

	/** Giá đóng cửa gần nhất tính đến ngày: {giá, ngày}; null nếu chưa có. */
	public Object[] priceAt(Timestamp date) {
		int id = DB.getSQLValueEx(get_TrxName(), "SELECT INV_Price_ID FROM INV_Price WHERE INV_Security_ID=? AND IsActive='Y' AND PriceDate<=? ORDER BY PriceDate DESC LIMIT 1", get_ID(), date);
		if (id <= 0) return null;
		BigDecimal p = DB.getSQLValueBDEx(get_TrxName(), "SELECT ClosePrice FROM INV_Price WHERE INV_Price_ID=?", id);
		Timestamp d = DB.getSQLValueTSEx(get_TrxName(), "SELECT PriceDate FROM INV_Price WHERE INV_Price_ID=?", id);
		return new Object[] { p, d };
	}

	@Override
	protected boolean beforeSave(boolean newRecord) {
		if (isBond()) {
			if (amt("FaceValue").signum() <= 0 || date("MaturityDate") == null) {
				log.saveError("Error", "Trái phiếu phải có mệnh giá và ngày đáo hạn");
				return false;
			}
		}
		return true;
	}
}
