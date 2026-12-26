package com.dcm.demo.service.booking;

import org.hibernate.resource.jdbc.spi.StatementInspector;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Ghi lại SQL Hibernate thực sự gửi (để kiểm chứng SELECT … FOR UPDATE trên MySQL). Chỉ dùng trong IT. */
public class BookingItSqlLog implements StatementInspector {
    static final List<String> STATEMENTS = new CopyOnWriteArrayList<>();

    @Override
    public String inspect(String sql) {
        STATEMENTS.add(sql);
        return sql;
    }
}
