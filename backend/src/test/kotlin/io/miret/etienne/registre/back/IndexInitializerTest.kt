package io.miret.etienne.registre.back

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.DefaultApplicationArguments
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.index.IndexField
import java.time.Duration

@SpringBootTest
class IndexInitializerTest {

  @Test
  fun `should create a TTL index on expiresAt`(
    @Autowired initializer: IndexInitializer,
    @Autowired db: ReactiveMongoTemplate,
  ) {
    initializer.run(DefaultApplicationArguments())

    val indexes = db.indexOps("sessions")
      .indexInfo
      .collectList()
      .block()

    assertThat(indexes).anySatisfy {
      assertThat(it.indexFields.map(IndexField::getKey))
        .containsExactly("expiresAt")
      assertThat(it.expireAfter).hasValue(Duration.ZERO)
    }
  }

}
