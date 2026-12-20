package nexus.io.table.crud;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

import com.jfinal.kit.Kv;
import nexus.io.db.activerecord.Db;
import nexus.io.db.activerecord.DbPro;
import nexus.io.db.activerecord.Row;
import nexus.io.db.activerecord.TableColumns;
import nexus.io.tio.utils.json.JsonUtils;

/** CRUD for resources with a numeric id. Applications supply identity, audit and response conventions. */
public class CrudService<D extends CrudDef<?, ?>, P> {
  public interface PageFactory<P> {
    P create(List<Kv> records, long total, long size, long current);
  }

  private final PageFactory<P> pages;

  public CrudService(PageFactory<P> pages) {
    this.pages = pages;
  }

  protected DbPro db() { return Db.use(); }
  protected boolean isAdmin() { return false; }
  protected Long owner(D def) { throw new IllegalStateException("Owner identity required"); }
  protected void echo(D def, List<Kv> records) {}
  protected void prepareUpdate(D def, Row row, TableColumns columns) {}
  protected void insert(D def, Row row, boolean copy) { db().save(def.getTable(), row); }
  protected Object parseTime(String text) { return Timestamp.valueOf(text); }

  protected Long toLong(Object value) {
    if (value == null || value.toString().trim().isEmpty()) {
      return null;
    }
    return value instanceof Number ? ((Number) value).longValue() : Long.valueOf(value.toString().trim());
  }

  protected void require(boolean condition, String message) {
    if (!condition) {
      throw new IllegalArgumentException(message);
    }
  }

  private TableColumns columns(D def) {
    return db().getConfig().getMetadata().columns(def.getTable());
  }

  private boolean restricted(D def) {
    return def.getOwnerColumn() != null && !isAdmin();
  }

  private boolean softDelete(D def, TableColumns columns) {
    return def.getDeletedColumn() != null && columns.has(def.getDeletedColumn());
  }

  public Kv save(D def, Map<String, Object> body) {
    require(!def.isAdminCreateOnly() || isAdmin(), "无此权限");
    Row row = toRow(def, body, true, columns(def));
    def.getRequiredColumns().forEach((column, message) -> {
      Object value = row.get(column);
      require(value != null && !value.toString().codePoints().allMatch(Character::isWhitespace), message);
    });
    CrudHook hook = def.getHook();
    if (hook != null) {
      hook.beforeSave(body, row);
    }
    if (!def.getUserDefaults().isEmpty() && !isAdmin()) {
      def.getUserDefaults().forEach(row::set);
    }
    db().tx(() -> {
      insert(def, row, false);
      if (hook != null) {
        hook.afterSave(body, row);
      }
      return true;
    });
    return get(def, row.getLong("id"));
  }

  public Kv copy(D def, Long id) {
    require(!def.isAdminCreateOnly() || isAdmin(), "无此权限");
    Kv source = rawRow(def, id, columns(def));
    require(source != null, "数据不存在");
    Row row = new Row();
    for (Object key : source.keySet()) {
      String column = key.toString();
      if (!"id".equals(column) && !def.getManagedColumns().contains(column)) {
        row.set(column, source.get(key));
      }
    }
    CrudHook hook = def.getHook();
    if (hook != null) {
      hook.beforeCopy(source, row);
    }
    db().tx(() -> {
      insert(def, row, true);
      if (hook != null) {
        hook.afterCopy(id, row);
      }
      return true;
    });
    return get(def, row.getLong("id"));
  }

  public Kv update(D def, Map<String, Object> body) {
    Long id = toLong(body.get("id"));
    require(id != null, "id不能为空");
    TableColumns columns = columns(def);
    boolean scoped = restricted(def);
    if (scoped) {
      require(rawRow(def, id, columns) != null, "数据不存在");
    }
    Row row = toRow(def, body, false, columns);
    CrudHook hook = def.getHook();
    db().tx(() -> {
      if (hook != null) {
        hook.beforeUpdate(id, body, row);
      }
      prepareUpdate(def, row, columns);
      if (!row.getColumns().isEmpty()) {
        if (scoped) {
          StringJoiner set = new StringJoiner(", ");
          List<Object> params = new ArrayList<>();
          row.getColumns().forEach((column, value) -> {
            set.add(column + "=?");
            params.add(value);
          });
          params.add(id);
          params.add(owner(def));
          db().update("update " + def.getTable() + " set " + set + " where id=? and " + def.getOwnerColumn() + "=?", params.toArray());
        } else {
          db().update(def.getTable(), "id", row.set("id", id));
        }
      }
      if (hook != null) {
        hook.afterUpdate(id, body);
      }
      return true;
    });
    return get(def, id);
  }

  public boolean delete(D def, Collection<Long> ids) {
    if (ids == null || ids.isEmpty()) {
      return true;
    }
    List<Object> params = new ArrayList<>(ids);
    String sql = softDelete(def, columns(def)) ? "update " + def.getTable() + " set " + def.getDeletedColumn() + "=1"
        : "delete from " + def.getTable();
    String statement = sql + " where id in (" + placeholders(ids.size()) + ")" + ownerFilter(def, params, false);
    return db().tx(() -> {
      if (def.getHook() != null) {
        def.getHook().beforeDelete(ids);
      }
      db().update(statement, params.toArray());
      return true;
    });
  }

  private String ownerFilter(D def, List<Object> params, boolean list) {
    // Lists are personal even when a privileged caller may access individual rows.
    if (def.getOwnerColumn() == null || (!list && !restricted(def))) {
      return "";
    }
    params.add(owner(def));
    return " and " + def.getOwnerColumn() + "=?";
  }

  private String visible(D def, TableColumns columns) {
    return softDelete(def, columns) ? " and " + def.getDeletedColumn() + "=0" : "";
  }

  private Kv rawRow(D def, Long id, TableColumns columns) {
    List<Object> params = new ArrayList<>();
    params.add(id);
    String sql = "select * from " + def.getTable() + " where id=?" + visible(def, columns) + ownerFilter(def, params, false);
    return db().findFirstMap(sql, params.toArray());
  }

  public Kv get(D def, Long id) {
    TableColumns columns = columns(def);
    Kv row = rawRow(def, id, columns);
    return row == null ? null : toVo(def, row, columns);
  }

  public Kv detail(D def, Long id) {
    Kv vo = get(def, id);
    if (vo != null) {
      echo(def, Collections.singletonList(vo));
      if (def.getHook() != null) {
        def.getHook().decorateDetail(vo);
      }
    }
    return vo;
  }

  public List<Kv> findByIds(D def, Collection<Long> ids) {
    if (ids == null || ids.isEmpty()) {
      return new ArrayList<>();
    }
    TableColumns columns = columns(def);
    List<Object> params = new ArrayList<>(ids);
    String where = " where id in (" + placeholders(ids.size()) + ")" + visible(def, columns) + ownerFilter(def, params, false);
    return select(def, columns, where, params, false);
  }

  public List<Kv> query(D def, Map<String, Object> model) {
    TableColumns columns = columns(def);
    List<Object> params = new ArrayList<>();
    String where = where(def, columns, model, Collections.emptyMap(), params);
    return select(def, columns, where + " order by id desc", params, true);
  }

  private List<Kv> select(D def, TableColumns columns, String tail, List<Object> params, boolean decorate) {
    List<Kv> result = new ArrayList<>();
    for (Kv row : db().findMaps("select * from " + def.getTable() + tail, params.toArray())) {
      result.add(toVo(def, row, columns));
    }
    if (decorate) {
      echo(def, result);
      if (def.getHook() != null) {
        def.getHook().decorateList(result);
      }
    }
    return result;
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> map(Object value) {
    return value instanceof Map ? (Map<String, Object>) value : Collections.emptyMap();
  }

  public P page(D def, Map<String, Object> request) {
    Long size = toLong(request.get("size"));
    Long current = toLong(request.get("current"));
    if (size == null) size = 10L;
    if (current == null) current = 1L;
    TableColumns columns = columns(def);
    List<Object> params = new ArrayList<>();
    String where = where(def, columns, map(request.get("model")), map(request.get("extra")), params);
    long total = db().queryLong("select count(*) from " + def.getTable() + where, params.toArray());
    String order = orderBy(columns.fields(), request.get("sort"), request.get("order"));
    params.add(size);
    params.add((current - 1) * size);
    return pages.create(select(def, columns, where + order + " limit ? offset ?", params, true), total, size, current);
  }

  public Kv toVo(D def, Kv row) {
    return toVo(def, row, columns(def));
  }

  private Kv toVo(D def, Kv row, TableColumns columns) {
    Kv vo = Kv.create();
    columns.fields().forEach((field, column) -> {
      if (!def.getHiddenColumns().contains(column)) {
        Object value = row.get(column);
        vo.set(field, value instanceof Timestamp ? ((Timestamp) value).toLocalDateTime() : value);
      }
    });
    return vo;
  }

  private Row toRow(D def, Map<String, Object> body, boolean insert, TableColumns columns) {
    Row row = new Row();
    for (Map.Entry<String, Object> entry : body.entrySet()) {
      String column = columns.fields().get(entry.getKey());
      if (column == null || def.getManagedColumns().contains(column)
          || (!insert && ("id".equals(column) || column.equals(def.getOwnerColumn())))
          || (def.getProtectedColumns().contains(column) && !isAdmin())) {
        continue;
      }
      Object value = entry.getValue();
      row.set(column, value instanceof Map || value instanceof Collection ? JsonUtils.toJson(value) : value);
    }
    return row;
  }

  private String where(D def, TableColumns columns, Map<String, Object> model, Map<String, Object> extra, List<Object> params) {
    StringBuilder where = new StringBuilder(" where 1=1").append(visible(def, columns));
    if (def.getFixedWhere() != null) {
      where.append(" and ").append(def.getFixedWhere());
    }
    where.append(ownerFilter(def, params, true));
    if (model != null) {
      for (Map.Entry<String, Object> entry : model.entrySet()) {
        String column = columns.fields().get(entry.getKey());
        Object value = entry.getValue();
        if (column == null || value == null || "".equals(value) || value instanceof Map || value instanceof Collection) {
          continue;
        }
        if (value instanceof String && def.getLikeColumns().contains(column)) {
          where.append(" and ").append(column).append(" like ?");
          params.add("%" + value + "%");
        } else {
          where.append(" and ").append(column).append("=?");
          params.add(value instanceof Boolean ? ((Boolean) value ? 1 : 0) : value);
        }
      }
    }
    extra.forEach((key, value) -> appendExtra(columns.fields(), key, value, where, params));
    if (def.getHook() != null && model != null) {
      def.getHook().appendWhere(model, where, params);
    }
    return where.toString();
  }

  private static String placeholders(int size) {
    return String.join(",", Collections.nCopies(size, "?"));
  }

  private void appendExtra(Map<String, String> fields, String key, Object value, StringBuilder where, List<Object> params) {
    int split = key.lastIndexOf('_');
    if (split < 0 || value == null || "".equals(value)) return;
    String column = fields.get(key.substring(0, split));
    if (column == null) return;
    String op;
    switch (key.substring(split + 1)) {
    case "like": op = " like "; value = "%" + value + "%"; break;
    case "likeLeft": op = " like "; value = "%" + value; break;
    case "likeRight": op = " like "; value = value + "%"; break;
    case "st": op = ">="; value = dayBoundary(value.toString(), true); break;
    case "ed": op = "<="; value = dayBoundary(value.toString(), false); break;
    case "start": case "ge": op = ">="; break;
    case "end": case "le": op = "<="; break;
    case "gt": op = ">"; break;
    case "lt": op = "<"; break;
    case "ne": op = "<>"; break;
    case "eq": op = "="; break;
    case "in": case "notIn":
      Collection<?> values = value instanceof Collection ? (Collection<?>) value : Arrays.asList(value.toString().split(","));
      if (!values.isEmpty()) {
        where.append(" and ").append(column).append(key.endsWith("_in") ? " in (" : " not in (").append(placeholders(values.size())).append(")");
        params.addAll(values);
      }
      return;
    default: return;
    }
    where.append(" and ").append(column).append(op).append("?");
    params.add(value);
  }

  private Object dayBoundary(String value, boolean start) {
    if (value.length() == 10) {
      LocalDate date = LocalDate.parse(value);
      return start ? date.atStartOfDay() : date.atTime(LocalTime.MAX);
    }
    return parseTime(value);
  }

  private String orderBy(Map<String, String> fields, Object sort, Object order) {
    String[] sorts = sort == null ? new String[0] : sort.toString().split(",");
    String[] orders = order == null ? new String[0] : order.toString().split(",");
    List<String> parts = new ArrayList<>();
    for (int i = 0; i < sorts.length; i++) {
      String column = fields.get(sorts[i].trim());
      if (column != null) {
        String dir = i < orders.length ? orders[i].trim() : "descending";
        boolean asc = "ascending".equals(dir) || "ascend".equals(dir) || "asc".equals(dir);
        parts.add(column + (asc ? " asc" : " desc"));
      }
    }
    return parts.isEmpty() ? " order by id desc" : " order by " + String.join(", ", parts);
  }
}
