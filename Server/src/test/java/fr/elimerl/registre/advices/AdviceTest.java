package fr.elimerl.registre.advices;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

public class AdviceTest {

  @Configuration
  @EnableWebMvc
  static class Config implements WebMvcConfigurer {
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
      registry.addResourceHandler("/resources/**").addResourceLocations("/resources/");
    }
  }

  private final AnnotationConfigWebApplicationContext context =
      new AnnotationConfigWebApplicationContext();
  private MockMvc mvc;

  @Before
  public void setUp() {
    context.setServletContext(new MockServletContext());
    context.register(Config.class, Advice.class);
    context.refresh();
    mvc = webAppContextSetup(context).build();
  }

  @After
  public void tearDown() {
    context.close();
  }

  @Test
  public void unknown_path() throws Exception {
    mvc.perform(get("/qldskjf"))
        .andExpect(status().isNotFound())
        .andExpect(view().name("error/not-found"));
  }

  @Test
  public void missing_resource() throws Exception {
    mvc.perform(get("/resources/missing.png"))
        .andExpect(status().isNotFound())
        .andExpect(view().name("error/not-found"));
  }
}
