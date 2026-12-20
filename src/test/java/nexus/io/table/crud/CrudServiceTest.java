package nexus.io.table.crud;

import static org.junit.Assert.*;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.sqlite.SQLiteDataSource;

import com.jfinal.kit.Kv;
import nexus.io.db.activerecord.ActiveRecordPlugin;
import nexus.io.db.activerecord.Db;
import nexus.io.db.activerecord.Row;
import nexus.io.db.activerecord.dialect.Sqlite3Dialect;
import nexus.io.table.crud.CrudDef.Resource;
import nexus.io.tio.http.server.router.HttpRequestRouter;

public class CrudServiceTest {
  @Test
  public void crudAndCallbacks() throws Exception {
    SQLiteDataSource source = new SQLiteDataSource();
    source.setUrl("jdbc:sqlite:file:crud?mode=memory&cache=shared");
    ActiveRecordPlugin plugin = new ActiveRecordPlugin(source, Connection.TRANSACTION_SERIALIZABLE).setDialect(new Sqlite3Dialect());
    try (Connection keepAlive = source.getConnection()) {
      plugin.start();
      Db.update("create table items(id integer primary key, display_name text, secret text, owner_id integer, deleted integer default 0)");
      CrudService<Resource, List<Kv>> service = new CrudService<Resource, List<Kv>>((list, total, size, current) -> {
        assertEquals(2, total);
        return list;
      }) {
        protected Long owner(Resource def) { return 5L; }
        protected void insert(Resource def, Row row, boolean copy) {
          if (copy) row.set("id", 2L);
          super.insert(def, row, copy);
        }
      };
      Resource def = new Resource("/items", "items").softDelete("deleted").like("display_name").ownedBy("owner_id")
          .protect("secret").hidden("secret").required("display_name", "name").userDefault("owner_id", 5L)
          .hook(new CrudHook() {
            public void afterSave(Map<String, Object> body, Row row) {
              if (row.getLong("id") == 3L) throw new IllegalStateException("rollback");
            }
            public void decorateDetail(Kv vo) { vo.set("detail", true); }
            public void decorateList(List<Kv> records) { records.forEach(vo -> vo.set("list", true)); }
            public void beforeCopy(Kv source, Row row) { row.set("display_name", "copy"); }
          });
      Map<String, Object> body = new HashMap<>();
      body.put("id", 1L);
      body.put("displayName", "one");
      body.put("secret", "blocked");
      body.put("ownerId", 9L);
      body.put("deleted", 1);
      body.put("notAColumn", 1);
      Kv saved = service.save(def, body);
      assertFalse(saved.containsKey("secret"));
      assertFalse(saved.containsKey("deleted"));
      assertNull(Db.queryStr("select secret from items where id=1"));
      assertTrue(service.detail(def, 1L).getBoolean("detail"));
      body.put("displayName", "updated");
      assertEquals("updated", service.update(def, body).getStr("displayName"));
      assertEquals("copy", service.copy(def, 1L).getStr("displayName"));
      assertEquals(2, service.findByIds(def, Arrays.asList(1L, 2L)).size());
      assertEquals(1, service.query(def, Collections.singletonMap("displayName", "dat")).size());
      Map<String, Object> page = new HashMap<>();
      page.put("extra", Collections.singletonMap("id_in", "1,2"));
      page.put("sort", "id;drop table items,id");
      page.put("order", "desc,ascending");
      page.put("size", 1);
      List<Kv> records = service.page(def, page);
      assertEquals(1, records.size());
      assertEquals("updated", records.get(0).getStr("displayName"));
      assertTrue(records.get(0).getBoolean("list"));
      body.put("id", 3L);
      try {
        service.save(def, body);
        fail();
      } catch (IllegalStateException expected) {
        assertEquals("rollback", expected.getMessage());
      }
      assertNull(service.get(def, 3L));
      Db.update("update items set owner_id=9 where id=2");
      assertNull(service.get(def, 2L));
      assertTrue(service.delete(def, Arrays.asList(1L, 2L)));
      assertNull(service.get(def, 1L));
      assertEquals(Long.valueOf(1), Db.queryLong("select count(*) from items where deleted=1"));
    } finally {
      plugin.stop();
    }
  }

  @Test
  public void standardAndOptionalRoutes() {
    List<String> routes = new ArrayList<>();
    HttpRequestRouter router = (HttpRequestRouter) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[] { HttpRequestRouter.class }, (proxy, method, args) -> routes.add(method.getName() + " " + args[0]));
    Resource def = new Resource("/items", "items");
    CrudRoutes.register(router, "/v1", def, action -> request -> null);
    assertEquals(9, routes.size());
    assertTrue(routes.contains("get /v1/items/{id:[0-9]+}"));
    routes.clear();
    CrudRoutes.register(router, "", def.cache().excel().customGet(), action -> request -> null);
    assertEquals(11, routes.size());
    assertTrue(routes.containsAll(Arrays.asList("post /items/refreshCache", "post /items/clearCache", "post /items/export")));
    assertFalse(routes.contains("get /items/{id:[0-9]+}"));
  }
}
