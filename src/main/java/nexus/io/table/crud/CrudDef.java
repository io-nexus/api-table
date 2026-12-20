package nexus.io.table.crud;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Trusted application configuration, never constructed from request parameters. */
public class CrudDef<D extends CrudDef<D, H>, H extends CrudHook> {
  private final String path;
  private final String table;
  private final Set<String> likeColumns = new HashSet<>();
  private final Set<String> hiddenColumns = new HashSet<>();
  private final Set<String> protectedColumns = new HashSet<>();
  private final Set<String> managedColumns = new HashSet<>();
  private final Map<String, String> requiredColumns = new HashMap<>();
  private final Map<String, Object> userDefaults = new HashMap<>();
  private String fixedWhere;
  private String ownerColumn;
  private String deletedColumn;
  private boolean adminCreateOnly;
  private boolean cache;
  private boolean excel;
  private boolean customGet;
  private H hook;

  protected CrudDef(String path, String table) {
    this.path = path;
    this.table = table;
  }

  public static final class Resource extends CrudDef<Resource, CrudHook> {
    public Resource(String path, String table) {
      super(path, table);
    }
  }

  @SuppressWarnings("unchecked")
  private D self() {
    return (D) this;
  }

  public D like(String... columns) {
    Collections.addAll(likeColumns, columns);
    return self();
  }

  public D hidden(String... columns) {
    Collections.addAll(hiddenColumns, columns);
    return self();
  }

  /** Only privileged callers may supply these columns. */
  public D protect(String... columns) {
    Collections.addAll(protectedColumns, columns);
    return self();
  }

  /** Excluded from client writes and copies, including privileged requests. */
  public D managed(String... columns) {
    Collections.addAll(managedColumns, columns);
    return self();
  }

  public D softDelete(String column) {
    deletedColumn = column;
    return managed(column).hidden(column);
  }

  public D ownedBy(String column) {
    ownerColumn = column;
    return self();
  }

  public D required(String column, String message) {
    requiredColumns.put(column, message);
    return self();
  }

  public D userDefault(String column, Object value) {
    userDefaults.put(column, value);
    return self();
  }

  public D adminCreateOnly() {
    adminCreateOnly = true;
    return self();
  }

  public D fixedWhere(String condition) {
    fixedWhere = condition;
    return self();
  }

  public D hook(H hook) {
    this.hook = hook;
    return self();
  }

  public D cache() {
    cache = true;
    return self();
  }

  public D excel() {
    excel = true;
    return self();
  }

  public D customGet() {
    customGet = true;
    return self();
  }

  public String getTable() { return table; }
  public String getPath() { return path; }
  public String getOwnerColumn() { return ownerColumn; }
  public String getDeletedColumn() { return deletedColumn; }
  public String getFixedWhere() { return fixedWhere; }
  public H getHook() { return hook; }
  public boolean isCache() { return cache; }
  public boolean isExcel() { return excel; }
  public boolean isCustomGet() { return customGet; }
  public boolean isAdminCreateOnly() { return adminCreateOnly; }
  public Set<String> getLikeColumns() { return likeColumns; }
  public Set<String> getHiddenColumns() { return hiddenColumns; }
  public Set<String> getProtectedColumns() { return protectedColumns; }
  public Set<String> getManagedColumns() { return managedColumns; }
  public Map<String, String> getRequiredColumns() { return requiredColumns; }
  public Map<String, Object> getUserDefaults() { return userDefaults; }
}
