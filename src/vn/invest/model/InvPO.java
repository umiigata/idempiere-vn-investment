package vn.invest.model;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.Properties;

import org.compiere.model.MTable;
import org.compiere.model.PO;
import org.compiere.model.POInfo;
import org.compiere.util.Env;

/** PO chung của plugin: đọc/ghi cột theo tên. */
public abstract class InvPO extends PO {
	private static final long serialVersionUID = 1L;

	protected InvPO(Properties ctx, int id, String trx) { super(ctx, id, trx); }
	protected InvPO(Properties ctx, ResultSet rs, String trx) { super(ctx, rs, trx); }

	/** Được gọi từ constructor của PO nên chỉ được trả về hằng số. */
	protected abstract String tableName();

	@Override protected POInfo initPO(Properties ctx) { return POInfo.getPOInfo(ctx, MTable.getTable_ID(tableName()), null); }
	@Override protected int get_AccessLevel() { return ACCESSLEVEL_CLIENTORG; }

	public BigDecimal amt(String col) {
		Object v = get_Value(col);
		return v == null ? Env.ZERO : (BigDecimal) v;
	}
	public Timestamp date(String col) { return (Timestamp) get_Value(col); }
	public int id(String col) { return get_ValueAsInt(col); }
	public String str(String col) { return get_ValueAsString(col); }
	public void set(String col, Object v) { set_ValueOfColumn(col, v); }
}
