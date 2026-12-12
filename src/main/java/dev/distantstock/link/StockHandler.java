package dev.distantstock.link;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import dev.distantstock.stock.StockCache;

import java.util.List;
import java.util.UUID;

final class StockHandler implements HttpHandler {
    @Override
    public void handle(HttpExchange ex) {
        try {
            if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
                LinkHttp.reply(ex, 405, "{\"ok\":false}");
                return;
            }
            if (!LinkHttp.auth(ex)) {
                return;
            }
            UUID freq = LinkHttp.queryUuid(ex.getRequestURI().getRawQuery(), "freq");
            List<StockCache.Entry> list = freq == null ? List.of() : StockCache.get(freq);
            var registries = dev.distantstock.stock.StockKeys.liveRegistries();
            StringBuilder sb = new StringBuilder("{\"ok\":true,\"items\":[");
            boolean first = true;
            for (StockCache.Entry e : list) {
                var line = dev.distantstock.stock.StockKeys.stockLine(e, registries);
                if (line == null) {
                    continue;
                }
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append("{\"id\":\"").append(LinkHttp.jsonEsc(line.itemId()))
                        .append("\",\"n\":").append(line.count());
                if (!line.keyNbt().isEmpty()) {
                    sb.append(",\"key\":\"").append(LinkHttp.jsonEsc(line.keyNbt())).append('"');
                }
                sb.append('}');
            }
            sb.append("]}");
            LinkHttp.reply(ex, 200, sb.toString());
        } catch (Exception e) {
            LinkHttp.reply(ex, 500, "{\"ok\":false}");
        }
    }
}
