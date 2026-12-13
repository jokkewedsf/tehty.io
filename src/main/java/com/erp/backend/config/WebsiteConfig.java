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
        for (String page : new String[] {"kutsu", "portaali", "lisatyo", "demo"}) {
            registry.addRedirectViewController("/" + page, "/" + page + "/").setKeepQueryParams(true);
            registry.addViewController("/" + page + "/").setViewName("forward:/" + page + "/index.html");
        }
    }
}
