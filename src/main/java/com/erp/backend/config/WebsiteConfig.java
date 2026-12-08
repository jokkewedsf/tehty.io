package com.erp.backend.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * The website is a static export bundled into this server (see Dockerfile). Its pages are folders
 * with an index.html; these map the folder addresses to those files.
 */
@Configuration
public class WebsiteConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        for (String page : new String[] {"kutsu", "portaali"}) {
            registry.addRedirectViewController("/" + page, "/" + page + "/").setKeepQueryParams(true);
            registry.addViewController("/" + page + "/").setViewName("forward:/" + page + "/index.html");
        }
    }
}
