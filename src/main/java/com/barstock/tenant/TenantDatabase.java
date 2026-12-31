package com.barstock.tenant;
import java.sql.*;
import java.util.Set;
import java.util.HashSet;
import java.lang.reflect.*;

/** RLS is authoritative for ORM, native queries, blobs and aggregates. */
public final class TenantDatabase {
    public static final Set<String> BUSINESS=Set.of("bar_locations","manager_note_mail_config","manager_note_mail_documents","manager_note_mail_deliveries",
        "manager_toast_configs","manager_toast_sales","manager_toast_receipts","manager_toast_empty_days","invoice_payments","labor_targets","managers_notes","menu_recipes","planned_shifts",
        "product_supplier_skus","products","purchase_orders","sales_item_recipes","sales_recipe_links","sales_reports",
        "shift_entries","stock_movements","supplier_invoice_items","supplier_invoices","suppliers","tip_day","tip_employee","tip_hours","tip_period");
    private TenantDatabase(){}
    public static void validate(Connection c,String schema)throws SQLException {
        if(!"PostgreSQL".equals(c.getMetaData().getDatabaseProductName()))throw new SQLException("Multiempresa exige PostgreSQL");
        try(var q=c.prepareStatement("SELECT NOT (rolsuper OR rolbypassrls OR rolcreaterole OR rolcreatedb) AND NOT has_schema_privilege(current_user, ?, 'CREATE') FROM pg_roles WHERE rolname=current_user")){
            q.setString(1,schema);try(var r=q.executeQuery()){if(!r.next()||!r.getBoolean(1))throw new SQLException("Rol runtime no restringido");}
        }
        try(var q=c.prepareStatement("""
            SELECT count(*)=2 FROM information_schema.columns WHERE table_schema=? AND table_name='app_users'
              AND is_nullable='NO' AND ((column_name='active' AND data_type='boolean')
                 OR (column_name='session_version' AND data_type='bigint'))
            """)){
            q.setString(1,schema);try(var r=q.executeQuery()){if(!r.next()||!r.getBoolean(1))throw new SQLException("Falta migración de ciclo de vida de cuentas: "+schema);}
        }
        try(var q=c.prepareStatement("""
            SELECT count(*)=2 FROM information_schema.columns WHERE table_schema=? AND table_name='tip_employee'
              AND ((column_name='user_id' AND is_nullable='NO') OR column_name='home_location_id')
            """)){
            q.setString(1,schema);try(var r=q.executeQuery()){if(!r.next()||!r.getBoolean(1))throw new SQLException("Falta migración de cuentas de empleados: "+schema);}
        }
        try(var q=c.prepareStatement("""
            SELECT count(*)=2 FROM pg_constraint k JOIN pg_class t ON t.oid=k.conrelid JOIN pg_namespace n ON n.oid=t.relnamespace
            WHERE n.nspname=? AND t.relname='tip_employee' AND k.contype='f' AND cardinality(k.conkey)=2
               AND k.conname IN ('tenant_tip_employee_user_fk','tenant_tip_employee_home_fk')
            """)){
            q.setString(1,schema);try(var r=q.executeQuery()){if(!r.next()||!r.getBoolean(1))throw new SQLException("FK de cuentas de empleados incompletas: "+schema);}
        }
        try(var q=c.prepareStatement("""
            SELECT count(*)=2 FROM pg_constraint k JOIN pg_class t ON t.oid=k.conrelid JOIN pg_namespace n ON n.oid=t.relnamespace
            WHERE n.nspname=? AND t.relname='tip_employee' AND k.contype='c' AND k.convalidated
               AND k.conname IN ('tip_employee_position_catalog_ck','tip_employee_position_legacy_ck')
            """)){
            q.setString(1,schema);try(var r=q.executeQuery()){if(!r.next()||!r.getBoolean(1))throw new SQLException("Falta migración de catálogo de puestos: "+schema);}
        }
        var expected=new HashSet<>(BUSINESS);if(schema.equals("barstock_demo"))expected.add("app_users");
        try(var q=c.prepareStatement("""
            SELECT t.relname, t.relrowsecurity AND t.relforcerowsecurity AND NOT pg_has_role(t.relowner,'MEMBER'),
              (SELECT count(*) FROM pg_policy p WHERE p.polrelid=t.oid AND p.polname='company_isolation')=1,
              (SELECT count(*) FROM pg_policy p WHERE p.polrelid=t.oid)=1
            FROM pg_class t JOIN pg_namespace n ON n.oid=t.relnamespace
            WHERE n.nspname=? AND t.relkind='r'
            """)){
            q.setString(1,schema);try(var rows=q.executeQuery()){while(rows.next()){
                String table=rows.getString(1);
                if(expected.remove(table)&&!(rows.getBoolean(2)&&rows.getBoolean(3)&&rows.getBoolean(4)))throw new SQLException("RLS inválida: "+schema+"."+table);
                if(!BUSINESS.contains(table)&&!Set.of("app_users","companies","company_audit","tip_period_creation_lock","flyway_schema_history").contains(table))throw new SQLException("Tabla sin clasificación multiempresa: "+schema+"."+table);
            }}
        }
        if(!expected.isEmpty())throw new SQLException("Tablas multiempresa faltantes: "+expected);
    }
    public static Connection scope(Connection c)throws SQLException{
        try{
            var scope=TenantContext.current();
            set(c,scope==null?"":Long.toString(scope.companyId()),scope==null?"":scope.actor(),
                   scope!=null&&scope.master()?scope.reason():"");
            // Session settings are established on every checkout (including anonymous identity queries).
            // Clear before returning to Hikari; on reset failure abort instead of reusing the socket.
            return (Connection)Proxy.newProxyInstance(Connection.class.getClassLoader(),new Class<?>[]{Connection.class},(p,m,a)->{
                if(m.getName().equals("close")){
                    if(!c.isClosed()){
                        try{if(!c.getAutoCommit()){c.rollback();c.setAutoCommit(true);}set(c,"","","");}
                        catch(SQLException ex){try{c.abort(Runnable::run);}catch(SQLException abort){ex.addSuppressed(abort);}throw ex;}
                        finally{c.close();}
                    }
                    return null;
                }
                if(m.getName().equals("unwrap")&&a[0]==Connection.class)return p;
                try{return m.invoke(c,a);}catch(InvocationTargetException e){throw e.getCause();}
            });
        }catch(SQLException|RuntimeException e){c.close();throw e;}
    }
    private static void set(Connection c,String company,String actor,String reason)throws SQLException{
        try(var q=c.prepareStatement("SELECT set_config('barstock.company_id',?,false),set_config('barstock.actor',?,false),set_config('barstock.support_reason',?,false)")){
            q.setString(1,company);q.setString(2,actor);q.setString(3,reason);q.execute();
        }
    }
}
