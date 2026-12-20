package nexus.io.table.crud;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import com.jfinal.kit.Kv;
import nexus.io.db.activerecord.Row;

/** Save/copy preparation precedes the transaction; after callbacks run inside it. */
public interface CrudHook {
  default void beforeSave(Map<String, Object> body, Row row) {}
  default void afterSave(Map<String, Object> body, Row row) {}
  default void beforeUpdate(Long id, Map<String, Object> body, Row row) {}
  default void afterUpdate(Long id, Map<String, Object> body) {}
  default void beforeDelete(Collection<Long> ids) {}
  default void beforeCopy(Kv source, Row row) {}
  default void afterCopy(Long sourceId, Row row) {}
  default void appendWhere(Map<String, Object> model, StringBuilder where, List<Object> params) {}
  default void decorateList(List<Kv> records) {}
  default void decorateDetail(Kv vo) {}
}
