package com.rasidi.app;

import android.content.*;
import android.database.*;
import android.database.sqlite.*;

public class Db extends SQLiteOpenHelper {
    public Db(Context c) { super(c, "rasidi.db", null, 2); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE tx(id INTEGER PRIMARY KEY AUTOINCREMENT,type TEXT NOT NULL,amount REAL NOT NULL,note TEXT,date INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE debts(id INTEGER PRIMARY KEY AUTOINCREMENT,person TEXT NOT NULL,type TEXT NOT NULL,amount REAL NOT NULL,remaining REAL NOT NULL,date INTEGER NOT NULL)");
        db.execSQL("ALTER TABLE tx ADD COLUMN category TEXT");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldV,int newV) { if(oldV<2) db.execSQL("ALTER TABLE tx ADD COLUMN category TEXT"); }
    public long addTx(String type,double amount,String note,long date) {
        ContentValues v=new ContentValues(); v.put("type",type); v.put("amount",amount); v.put("note",note); v.put("date",date);
        return getWritableDatabase().insert("tx",null,v);
    }
    public Cursor transactions() { return getReadableDatabase().rawQuery("SELECT * FROM tx ORDER BY date DESC,id DESC",null); }
    public Cursor debts() { return getReadableDatabase().rawQuery("SELECT * FROM debts ORDER BY date DESC,id DESC",null); }
    public double sum(String type,long from,long to) {
        Cursor c=getReadableDatabase().rawQuery("SELECT COALESCE(SUM(amount),0) FROM tx WHERE type=? AND date>=? AND date<?",new String[]{type,String.valueOf(from),String.valueOf(to)});
        double x=0; if(c.moveToFirst()) x=c.getDouble(0); c.close(); return x;
    }
    public double balance(double opening) {
        Cursor c=getReadableDatabase().rawQuery("SELECT COALESCE(SUM(CASE WHEN type IN ('INCOME','BORROW','LEND_REPAY') THEN amount ELSE -amount END),0) FROM tx",null);
        double x=opening; if(c.moveToFirst()) x+=c.getDouble(0); c.close(); return x;
    }
    public long addDebt(String person,String type,double amount,long date) {
        ContentValues v=new ContentValues(); v.put("person",person); v.put("type",type); v.put("amount",amount); v.put("remaining",amount); v.put("date",date);
        long id=getWritableDatabase().insert("debts",null,v);
        addTx(type.equals("LENT")?"LEND":"BORROW",amount,(type.equals("LENT")?"سلفت إلى ":"استلفت من ")+person,date);
        return id;
    }
    public void repay(long id,double amount) {
        SQLiteDatabase db=getWritableDatabase(); Cursor c=db.rawQuery("SELECT person,type,remaining FROM debts WHERE id=?",new String[]{String.valueOf(id)});
        if(!c.moveToFirst()){c.close();return;} String person=c.getString(0),type=c.getString(1); double rem=c.getDouble(2); c.close();
        if(amount<=0 || amount>rem+0.0001)return;
        ContentValues v=new ContentValues(); v.put("remaining",Math.max(0,rem-amount)); db.update("debts",v,"id=?",new String[]{String.valueOf(id)});
        addTx(type.equals("LENT")?"LEND_REPAY":"BORROW_REPAY",amount,(type.equals("LENT")?"استرجاع من ":"تسديد إلى ")+person,System.currentTimeMillis());
    }
    public void deleteDebt(long id) {
        SQLiteDatabase db=getWritableDatabase(); Cursor c=db.rawQuery("SELECT type,amount,person,date FROM debts WHERE id=?",new String[]{String.valueOf(id)});
        if(c.moveToFirst()) { String type=c.getString(0),person=c.getString(2); double amount=c.getDouble(1); long date=c.getLong(3); c.close();
            db.delete("tx","type=? AND amount=? AND note=? AND date=?",new String[]{type.equals("LENT")?"LEND":"BORROW",String.valueOf(amount),(type.equals("LENT")?"سلفت إلى ":"استلفت من ")+person,String.valueOf(date)});
        } else c.close();
        db.delete("debts","id=?",new String[]{String.valueOf(id)});
    }
    public void deleteTx(long id) { getWritableDatabase().delete("tx","id=?",new String[]{String.valueOf(id)}); }
    public void updateTx(long id,double amount,String note) { ContentValues v=new ContentValues();v.put("amount",amount);v.put("note",note);getWritableDatabase().update("tx",v,"id=?",new String[]{String.valueOf(id)}); }
    public void setCategory(long id,String cat) { ContentValues v=new ContentValues(); v.put("category",cat); getWritableDatabase().update("tx",v,"id=?",new String[]{String.valueOf(id)}); }
    public Cursor categoryTotals(long from) { return getReadableDatabase().rawQuery("SELECT COALESCE(category,'أخرى') k,SUM(amount) s FROM tx WHERE type='EXPENSE' AND date>=? GROUP BY k ORDER BY s DESC",new String[]{String.valueOf(from)}); }
    public Cursor people() { return getReadableDatabase().rawQuery("SELECT person,SUM(CASE WHEN type='LENT' THEN remaining ELSE -remaining END) FROM debts GROUP BY person ORDER BY MAX(date) DESC",null); }
    public Cursor personLog(String p) { return getReadableDatabase().rawQuery("SELECT type,amount,date FROM tx WHERE note IN (?,?,?,?) ORDER BY date DESC,id DESC",new String[]{"سلفت إلى "+p,"استلفت من "+p,"استرجاع من "+p,"تسديد إلى "+p}); }
    public double remaining(String p,String type) {
        Cursor c=getReadableDatabase().rawQuery("SELECT COALESCE(SUM(remaining),0) FROM debts WHERE person=? AND type=?",new String[]{p,type});
        double x=c.moveToFirst()?c.getDouble(0):0; c.close(); return x;
    }
    public void payPerson(String p,String type,double amount) {
        SQLiteDatabase db=getWritableDatabase(); double left=amount;
        Cursor c=db.rawQuery("SELECT id,remaining FROM debts WHERE person=? AND type=? AND remaining>0 ORDER BY date,id",new String[]{p,type});
        while(left>0.0001 && c.moveToNext()) { double take=Math.min(left,c.getDouble(1)); ContentValues v=new ContentValues(); v.put("remaining",c.getDouble(1)-take); db.update("debts",v,"id=?",new String[]{c.getString(0)}); left-=take; }
        c.close();
        addTx(type.equals("LENT")?"LEND_REPAY":"BORROW_REPAY",amount,(type.equals("LENT")?"استرجاع من ":"تسديد إلى ")+p,System.currentTimeMillis());
    }
    public void deleteDebtAt(String p,long date) {
        Cursor c=getReadableDatabase().rawQuery("SELECT id FROM debts WHERE person=? AND date=?",new String[]{p,String.valueOf(date)});
        long id=c.moveToFirst()?c.getLong(0):-1; c.close(); if(id>=0) deleteDebt(id);
    }
}
