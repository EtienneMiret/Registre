package fr.elimerl.registre.search;

import java.util.List;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import fr.elimerl.registre.entities.Record;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@RunWith(SpringJUnit4ClassRunner.class)
@ContextConfiguration("/applicationContext.xml")
@Transactional("transactionManager")
public class SearchOrderTest {

  @PersistenceContext(unitName = "Registre")
  private EntityManager em;

  private List<Record> results(String column, boolean descending) {
    var builder = em.getCriteriaBuilder();
    var query = builder.createQuery(Record.class);
    var root = query.from(Record.class);
    query.select(root);
    query.orderBy(new SearchOrder(column, descending).createOrders(builder, root));
    return em.createQuery(query).getResultList();
  }

  @Test
  public void order_by_title_ignores_case() {
    em.find(Record.class, 7L).setTitle("abbey");

    assertThat(results("title", false)).extracting(Record::getTitle)
        .startsWith("abbey", "Alerte aux Pieds-Bleus");
    assertThat(results("title", true)).extracting(Record::getTitle)
        .endsWith("Alerte aux Pieds-Bleus", "abbey");
  }

  @Test
  public void order_by_series_uses_names_and_keeps_standalone_records() {
    assertThat(results("series", false)).extracting(Record::getId)
        .containsExactly(0L, 6L, 7L, 8L, 1L, 5L, 4L, 3L, 9L, 2L);
  }

  @Test
  public void order_by_number_is_numeric_and_puts_missing_numbers_last() {
    em.find(Record.class, 8L).setNumber(2);

    assertThat(results("number", true)).extracting(Record::getNumber)
        .containsExactly(26, 12, 10, 2, null, null, null, null, null, null);
  }

  @Test
  public void order_by_type_groups_records() {
    assertThat(results("type", true)).extracting(Record::getType)
        .containsExactly("movie", "movie", "movie", "comic", "comic",
            "comic", "comic", "book", "book", "book");
  }

  @Test
  public void unknown_columns_use_the_default_order() {
    assertThat(results("comment", true)).containsExactlyElementsOf(results("", false));
  }
}
