package fr.elimerl.registre.search;

import java.util.List;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Nulls;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Root;

import fr.elimerl.registre.entities.Record;

/** Ordering of the records returned by a search. */
public record SearchOrder(String column, boolean descending) {

  public List<Order> createOrders(CriteriaBuilder builder, Root<Record> root) {
    final Order series = builder.asc(root.get("series"));
    final Order number = builder.asc(root.get("number"));
    final Order title = builder.asc(root.get("title"));
    final Order id = builder.asc(root.get("id"));

    return switch (column) {
      case "title" -> List.of(
          order(builder, builder.lower(root.get("title"))), series, number, id);
      case "series" -> List.of(
          order(builder, builder.lower(root.join("series", JoinType.LEFT).get("name"))),
          number, title, id);
      case "number" -> List.of(order(builder, root.get("number")), series, title, id);
      case "type" -> List.of(order(builder, root.type()), series, number, title, id);
      case null, default -> List.of(series, number, title, id);
    };
  }

  private Order order(CriteriaBuilder builder, Expression<?> expression) {
    return descending
        ? builder.desc(expression, Nulls.LAST)
        : builder.asc(expression, Nulls.LAST);
  }
}
