package nexus.io.table.services;

import nexus.io.db.activerecord.Db;

public class TableColumnService {
  private final DbService dbService = new DbService();

  public boolean isExists(String column, String tableName) {
    return Db.use().getConfig().getMetadata().columns(tableName).has(column);
  }

  public boolean clear(String tableName) {
    Db.use().getConfig().getMetadata().invalidate(tableName);
    return true;
  }

  public void addColumn(String tableName, String field, String type, String comment) {
    dbService.addColumn(tableName, field, type, comment);
    clear(tableName);
  }
}
