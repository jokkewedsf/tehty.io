package com.erp.backend.tenancy;

import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;

import javax.naming.NameNotFoundException;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.InitialDirContext;

import org.springframework.stereotype.Component;

/** Reads DNS TXT records, to verify that a company controls a custom domain. */
@Component
public class DnsTxtLookup {

    public List<String> txt(String name) {
        Hashtable<String, String> environment = new Hashtable<>();
        environment.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
        environment.put("com.sun.jndi.dns.timeout.initial", "2000");
        environment.put("com.sun.jndi.dns.timeout.retries", "2");
        List<String> values = new ArrayList<>();
        try {
            InitialDirContext dns = new InitialDirContext(environment);
            Attributes attributes = dns.getAttributes("dns:/" + name, new String[] {"TXT"});
            Attribute txt = attributes.get("TXT");
            if (txt == null) return values;
            NamingEnumeration<?> records = txt.getAll();
            while (records.hasMore()) {
                values.add(String.valueOf(records.next()).replace("\"", "").trim());
            }
        } catch (NameNotFoundException e) {
            return values;
        } catch (NamingException e) {
            throw new IllegalStateException("DNS-kysely epäonnistui. Yritä hetken kuluttua uudelleen.", e);
        }
        return values;
    }
}
