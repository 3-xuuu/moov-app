package com.moovpark.moovapp.center.internal;

import org.springframework.stereotype.Component;

import javax.naming.Context;
import javax.naming.NamingEnumeration;
import javax.naming.NameNotFoundException;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;

/** {@link DnsLookup} dùng bộ phân giải của hệ điều hành: TXT qua JNDI DNS, A/AAAA qua {@link InetAddress} (đi theo CNAME). Có thời hạn chờ ngắn để một lần kiểm không treo luồng. */
@Component
class SystemDnsLookup implements DnsLookup {

    @Override
    public List<String> txt(String name) {
        Hashtable<String, String> env = new Hashtable<>();
        env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.dns.DnsContextFactory");
        env.put("com.sun.jndi.dns.timeout.initial", "2000");
        env.put("com.sun.jndi.dns.timeout.retries", "2");
        List<String> values = new ArrayList<>();
        DirContext context = null;
        try {
            context = new InitialDirContext(env);
            Attributes attributes = context.getAttributes(name, new String[]{"TXT"});
            Attribute txt = attributes.get("TXT");
            if (txt != null) {
                NamingEnumeration<?> all = txt.getAll();
                while (all.hasMore()) {
                    // JNDI trả mỗi bản ghi TXT dạng `"đoạn 1" "đoạn 2"` (các đoạn tối đa 255 byte): nối lại và bỏ dấu nháy.
                    values.add(String.valueOf(all.next()).replace("\" \"", "").replace("\"", "").trim());
                }
            }
        } catch (NameNotFoundException e) {
            // Tên không tồn tại (NXDOMAIN): không có bản ghi.
        } catch (NamingException e) {
            // Hết thời hạn, máy chủ DNS không trả lời, SERVFAIL...: KHÔNG phải "không có bản ghi". Báo không tra được để kiểm lại định kỳ bỏ qua lượt này (resolver của VM hỏng vài giờ
            // không được làm mọi tên miền của khách ngừng chạy).
            throw new UnavailableException("Không tra được DNS của " + name, e);
        } finally {
            if (context != null) {
                try {
                    context.close();
                } catch (NamingException ignored) {
                    // đã đóng
                }
            }
        }
        return values;
    }

    @Override
    public List<String> addresses(String host) {
        try {
            List<String> ips = new ArrayList<>();
            for (InetAddress address : InetAddress.getAllByName(host)) {
                ips.add(address.getHostAddress());
            }
            return ips;
        } catch (UnknownHostException e) {
            return List.of();
        }
    }
}
