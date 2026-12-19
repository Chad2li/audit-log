package io.github.chad2li.audit.storage.es8;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.Conflicts;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.ErrorCause;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.DeleteByQueryRequest;
import co.elastic.clients.elasticsearch.core.DeleteByQueryResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.transport.ElasticsearchTransport;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditClientException;
import io.github.chad2li.audit.storage.es.EsAuditDocument;
import io.github.chad2li.audit.storage.es.EsDeleteResult;
import io.github.chad2li.audit.storage.es.EsIndexNames;
import org.apache.http.util.EntityUtils;
import org.elasticsearch.client.Request;
import org.elasticsearch.client.Response;
import org.elasticsearch.client.ResponseException;
import org.elasticsearch.client.RestClient;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 基于 ES 8 {@code ElasticsearchClient} 的实现。 */
public class ElasticsearchJavaEsAuditClient implements EsAuditClient {
    private static final int MAX_REASONS = 3;
    private static final Pattern CAT_INDEX_NAME = Pattern.compile("\"index\"\\s*:\\s*\"([^\"]+)\"");

    private final ElasticsearchClient client;
    private final RestClient restClient;

    public ElasticsearchJavaEsAuditClient(ElasticsearchClient client) {
        this(client, extractRestClient(client));
    }

    public ElasticsearchJavaEsAuditClient(ElasticsearchClient client, RestClient restClient) {
        if (client == null) {
            throw new IllegalArgumentException("ElasticsearchClient must not be null");
        }
        if (restClient == null) {
            throw new IllegalArgumentException("RestClient must not be null");
        }
        this.client = client;
        this.restClient = restClient;
    }

    /** 从 ElasticsearchClient 的本机 transport 提取 RestClient；非 REST transport 抛 IllegalStateException。 */
    public static RestClient extractRestClient(ElasticsearchClient client) {
        if (client == null) {
            throw new IllegalArgumentException("ElasticsearchClient must not be null");
        }
        ElasticsearchTransport transport = client._transport();
        if (transport instanceof RestClientTransport) {
            return ((RestClientTransport) transport).restClient();
        }
        throw new IllegalStateException("cannot extract RestClient from ElasticsearchClient transport; "
                + "register a RestClient bean for audit index admin operations");
    }

    @Override
    public void bulkIndex(String index, List<EsAuditDocument> documents) {
        BulkRequest.Builder builder = new BulkRequest.Builder();
        for (EsAuditDocument document : documents) {
            builder.operations(op -> op.index(i -> i
                    .index(index)
                    .id(document.getId())
                    .document(document.getSource())));
        }
        BulkResponse response;
        try {
            response = client.bulk(builder.build());
        } catch (IOException e) {
            throw wrapBulk(index, e);
        } catch (ElasticsearchException e) {
            throw wrapBulk(index, e);
        } catch (RuntimeException e) {
            throw wrapBulk(index, e);
        }
        if (response.errors()) {
            throw new EsAuditClientException("bulk index failed: " + failureReasons(response));
        }
    }

    private static EsAuditClientException wrapBulk(String index, Exception e) {
        return new EsAuditClientException("bulk index failed for index " + index, e);
    }

    private static List<String> failureReasons(BulkResponse response) {
        List<String> reasons = new ArrayList<String>();
        for (BulkResponseItem item : response.items()) {
            ErrorCause error = item.error();
            if (error != null) {
                reasons.add(error.reason());
                if (reasons.size() >= MAX_REASONS) {
                    break;
                }
            }
        }
        return reasons;
    }

    @Override
    public long deleteByCreatedAtBefore(String index, long cutoffEpochMillis, int maxDocs) {
        return deleteByCreatedAtBeforeDetailed(index, cutoffEpochMillis, maxDocs).getDeleted();
    }

    @Override
    public EsDeleteResult deleteByCreatedAtBeforeDetailed(String index, long cutoffEpochMillis, int maxDocs) {
        DeleteByQueryRequest.Builder builder = new DeleteByQueryRequest.Builder()
                .index(index)
                .query(q -> q.range(r -> r.longNumber(ln -> ln.field("createdAt").lt(cutoffEpochMillis))))
                .conflicts(Conflicts.Proceed);
        if (maxDocs > 0) {
            builder.maxDocs((long) maxDocs);
        }
        DeleteByQueryResponse response;
        try {
            response = client.deleteByQuery(builder.build());
        } catch (IOException e) {
            throw wrapDelete(index, e);
        } catch (ElasticsearchException e) {
            throw wrapDelete(index, e);
        } catch (RuntimeException e) {
            throw wrapDelete(index, e);
        }
        if (Boolean.TRUE.equals(response.timedOut())) {
            throw new EsAuditClientException("delete by query timed out for index " + index
                    + ", deleted=" + response.deleted());
        }
        if (response.failures() != null && !response.failures().isEmpty()) {
            throw new EsAuditClientException("delete by query had failures for index " + index
                    + ": " + response.failures());
        }
        long deleted = response.deleted() == null ? 0L : response.deleted();
        long conflicts = response.versionConflicts() == null ? 0L : response.versionConflicts();
        return new EsDeleteResult(deleted, conflicts);
    }

    private static EsAuditClientException wrapDelete(String index, Exception e) {
        return new EsAuditClientException("delete by query failed for index " + index, e);
    }

    @Override
    public boolean indexExists(String index) {
        try {
            return client.indices().exists(e -> e.index(index)).value();
        } catch (IOException e) {
            throw wrapExists(index, e);
        } catch (ElasticsearchException e) {
            throw wrapExists(index, e);
        } catch (RuntimeException e) {
            throw wrapExists(index, e);
        }
    }

    private static EsAuditClientException wrapExists(String index, Exception e) {
        return new EsAuditClientException("check index existence failed for index " + index, e);
    }

    @Override
    public void createIndex(String index, String createIndexBody) {
        try {
            client.indices().create(c -> c.index(index).withJson(new StringReader(createIndexBody)));
        } catch (IOException e) {
            throw new EsAuditClientException("create index failed for index " + index, e);
        } catch (ElasticsearchException e) {
            if (isAlreadyExists(e)) {
                return;
            }
            throw new EsAuditClientException("create index failed for index " + index, e);
        } catch (RuntimeException e) {
            throw new EsAuditClientException("create index failed for index " + index, e);
        }
    }

    @Override
    public boolean ilmPolicyExists(String policyName) {
        requireValidName(policyName, "ilm policy");
        try {
            Response response = restClient.performRequest(
                    new Request("GET", "/_ilm/policy/" + policyName));
            return response.getStatusLine().getStatusCode() < 300;
        } catch (ResponseException e) {
            if (e.getResponse() != null
                    && e.getResponse().getStatusLine().getStatusCode() == 404) {
                return false;
            }
            throw new EsAuditClientException("check ilm policy failed for " + policyName, e);
        } catch (IOException e) {
            throw new EsAuditClientException("check ilm policy failed for " + policyName, e);
        } catch (RuntimeException e) {
            throw new EsAuditClientException("check ilm policy failed for " + policyName, e);
        }
    }

    @Override
    public void putIlmPolicy(String policyName, String body) {
        requireValidName(policyName, "ilm policy");
        send("PUT", "/_ilm/policy/" + policyName, body, "put ilm policy failed for " + policyName);
    }

    @Override
    public void putIndexTemplate(String templateName, String body) {
        requireValidName(templateName, "index template");
        send("PUT", "/_index_template/" + templateName, body,
                "put index template failed for " + templateName);
    }

    @Override
    public void putAlias(String index, String alias) {
        requireValidName(index, "index");
        requireValidName(alias, "alias");
        send("PUT", "/" + index + "/_alias/" + alias, null,
                "put alias failed for index " + index + " alias " + alias);
    }

    @Override
    public void putIndexSettings(String index, String body) {
        requireValidName(index, "index");
        send("PUT", "/" + index + "/_settings", body,
                "put index settings failed for index " + index);
    }

    @Override
    public List<String> listIndices(String pattern) {
        requireValidPattern(pattern);
        Response response = send("GET",
                "/_cat/indices/" + pattern + "?format=json&h=index", null,
                "list indices failed for pattern " + pattern);
        List<String> names = new ArrayList<String>();
        try {
            String json = response.getEntity() == null
                    ? "" : EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8);
            Matcher matcher = CAT_INDEX_NAME.matcher(json);
            while (matcher.find()) {
                names.add(matcher.group(1));
            }
        } catch (IOException e) {
            throw new EsAuditClientException("list indices failed for pattern " + pattern, e);
        }
        return names;
    }


    private static void requireValidName(String name, String label) {
        if (!EsIndexNames.isValidIndexName(name)) {
            throw new IllegalArgumentException("invalid elasticsearch " + label + " name: " + name);
        }
    }

    private static void requireValidPattern(String pattern) {
        if (!EsIndexNames.isValidPattern(pattern)) {
            throw new IllegalArgumentException("invalid elasticsearch index pattern: " + pattern);
        }
    }

    private Response send(String method, String path, String body, String error) {
        Request request = new Request(method, path);
        if (body != null) {
            request.setJsonEntity(body);
        }
        try {
            return restClient.performRequest(request);
        } catch (IOException e) {
            throw new EsAuditClientException(error, e);
        } catch (RuntimeException e) {
            throw new EsAuditClientException(error, e);
        }
    }

    private static boolean isAlreadyExists(ElasticsearchException e) {
        ErrorCause error = e.error();
        if (error != null && "resource_already_exists_exception".equals(error.type())) {
            return true;
        }
        String message = e.getMessage();
        return message != null && message.contains("resource_already_exists_exception");
    }
}
