package com.tallyjob.imports.internal;

import org.hibernate.type.format.jackson.JacksonJsonFormatMapper;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class ImportPersistenceConfiguration {
    @Bean
    HibernatePropertiesCustomizer losslessJsonbMapper() {
        return properties -> properties.put("hibernate.type.json_format_mapper",
                new JacksonJsonFormatMapper(ImportJson.mapper()));
    }
}
