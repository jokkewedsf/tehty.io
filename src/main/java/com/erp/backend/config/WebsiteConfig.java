package com.erp.backend.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * The website is a static export bundled into this server (see Dockerfile). Its pages are folders
 * with an index.html; these map the folder addresses to those files.
 */
@Configuration
public class WebsiteConfig implements WebMvcConfigurer {

    private final CompanyIdResolver companyIdResolver;

    public WebsiteConfig(CompanyIdResolver companyIdResolver) {
        this.companyIdResolver = companyIdResolver;
    }

    @Override
    public void addArgumentResolvers(java.util.List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(companyIdResolver);
    }

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        for (String page : new String[] {"kutsu", "portaali", "lisatyo", "reklamaatio", "palaute", "demo", "yhdista"}) {
            registry.addRedirectViewController("/" + page, "/" + page + "/").setKeepQueryParams(true);
            registry.addViewController("/" + page + "/").setViewName("forward:/" + page + "/index.html");
        }
    }

    /** The web app manifest's own type, so browsers treat it as one. */
    @org.springframework.context.annotation.Bean
    org.springframework.boot.web.server.WebServerFactoryCustomizer<org.springframework.boot.web.servlet.server.ConfigurableServletWebServerFactory> manifestMimeType() {
        return factory -> {
            org.springframework.boot.web.server.MimeMappings mappings = new org.springframework.boot.web.server.MimeMappings(org.springframework.boot.web.server.MimeMappings.DEFAULT);
            mappings.add("webmanifest", "application/manifest+json");
            factory.setMimeMappings(mappings);
        };
    }
}
