package com.amigoscode.assistant.course;

import com.amigoscode.assistant.config.AssistantProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Serves the corpus itself at /tutorial/** so a citation like {@code 05-transactions.html#rollback}
 * can be opened as {@code http://localhost:8082/tutorial/05-transactions.html#rollback}.
 */
@Configuration
public class TutorialWebConfig implements WebMvcConfigurer {

    private final AssistantProperties props;

    public TutorialWebConfig(AssistantProperties props) {
        this.props = props;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        if (props.corpus() == null || props.corpus().path() == null) {
            return; // e.g. in web-slice tests
        }
        String location = props.corpus().dir().toAbsolutePath().normalize().toUri().toString();
        registry.addResourceHandler("/tutorial/**")
                .addResourceLocations(location.endsWith("/") ? location : location + "/");
    }
}
