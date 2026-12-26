package com.doctorops.model;

public class QueryRequest {

    private String sql;
    private boolean confirmWrite;

    public String getSql() { return sql; }
    public void setSql(String sql) { this.sql = sql; }

    public boolean isConfirmWrite() { return confirmWrite; }
    public void setConfirmWrite(boolean confirmWrite) { this.confirmWrite = confirmWrite; }
}
