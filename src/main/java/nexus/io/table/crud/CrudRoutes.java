package nexus.io.table.crud;

import java.util.function.Function;

import nexus.io.tio.http.server.handler.HttpRequestHandler;
import nexus.io.tio.http.server.router.HttpRequestRouter;

public final class CrudRoutes {
  private CrudRoutes() {}

  public enum Action { SAVE, COPY, UPDATE, DELETE, DETAIL, QUERY, FIND_BY_IDS, PAGE, CACHE, EXPORT, GET }

  public static void register(HttpRequestRouter router, String prefix, CrudDef<?, ?> def,
      Function<Action, HttpRequestHandler> handlers) {
    String path = prefix + def.getPath();
    router.post(path, handlers.apply(Action.SAVE));
    router.post(path + "/copy", handlers.apply(Action.COPY));
    router.put(path, handlers.apply(Action.UPDATE));
    router.delete(path, handlers.apply(Action.DELETE));
    router.get(path + "/detail", handlers.apply(Action.DETAIL));
    router.post(path + "/query", handlers.apply(Action.QUERY));
    router.post(path + "/findByIds", handlers.apply(Action.FIND_BY_IDS));
    router.post(path + "/page", handlers.apply(Action.PAGE));
    if (def.isCache()) {
      HttpRequestHandler cache = handlers.apply(Action.CACHE);
      router.post(path + "/refreshCache", cache);
      router.post(path + "/clearCache", cache);
    }
    if (def.isExcel()) {
      router.post(path + "/export", handlers.apply(Action.EXPORT));
    }
    if (!def.isCustomGet()) {
      router.get(path + "/{id:[0-9]+}", handlers.apply(Action.GET));
    }
  }
}
