package dev.busbooking.api;

import io.javalin.http.Handler;
import io.javalin.router.JavalinDefaultRoutingApi;

import java.util.Objects;

final class ApiDocs {
    private ApiDocs() {}

    static void register(JavalinDefaultRoutingApi routes) {
        Handler spec = resource("/openapi.json", "application/json");
        routes.get("/v3/api-docs", spec, Access.PUBLIC);
        routes.get("/openapi.json", spec, Access.PUBLIC);
        routes.get("/swagger", ctx -> ctx.redirect("/swagger-ui/index.html"), Access.PUBLIC);

        String assets = "/META-INF/resources/webjars/swagger-ui/5.36.0/";
        routes.get("/swagger-ui/swagger-ui.css",
            resource(assets + "swagger-ui.css", "text/css"), Access.PUBLIC);
        routes.get("/swagger-ui/swagger-ui-bundle.js",
            resource(assets + "swagger-ui-bundle.js", "text/javascript"), Access.PUBLIC);
    }

    private static Handler resource(String path, String contentType) {
        var url = Objects.requireNonNull(ApiDocs.class.getResource(path), "Missing resource: " + path);
        return ctx -> ctx.contentType(contentType).result(url.openStream());
    }
}
