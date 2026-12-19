package io.github.chad2li.audit.storage.es7;

import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditClientException;
import io.github.chad2li.audit.storage.es.EsAuditDocument;
import io.github.chad2li.audit.storage.es.EsDeleteResult;
import io.github.chad2li.audit.storage.es.EsIndexNames;
import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.bulk.BulkRequest;
import org.elasticsearch.action.bulk.BulkResponse;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.index.query.QueryBuilders;
import org.elasticsearch.index.reindex.BulkByScrollResponse;
import org.elasticsearch.index.reindex.DeleteByQueryRequest;
import org.elasticsearch.index.reindex.ScrollableHitSource;
import org.elasticsearch.client.Request;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.Response;
import org.elasticsearch.client.ResponseException;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestHighLevelClient;
import org.elasticsearch.client.indices.CreateIndexRequest;
import org.elasticsearch.client.indices.GetIndexRequest;
import org.apache.http.util.EntityUtils;
import org.elasticsearch.xcontent.XContentType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 基于 ES 7 {@code RestHighLevelClient} 的实现。 */
public class RestHighLevelEsAuditClient implements EsAuditClient {
    private static final Pattern CAT_INDEX_NAME = Pattern.compile("\"index\"\\s*:\\s*\"([^\"]+)\"");
    private final RestHighLevelClient client;
    private final RestClient restClient;

    public RestHighLevelEsAuditClient(RestHighLevelClient client) {
        this.client = client;
        this.restClient = client.getLowLevelClient();
    }

    @Override
    public void bulkIndex(String index, List<EsAuditDocument> documents) {
        BulkRequest request = new BulkRequest();
        for (EsAuditDocument document : documents) {
            request.add(new IndexRequest(index).id(document.getId()).source(document.getSource()));
        }
        BulkResponse response;
        try {
            response = client.bulk(request, RequestOptions.DEFAULT);
        } catch (IOException e) {
            throw new EsAuditClientException("bulk index failed for index " + index, e);
        } catch (RuntimeException e) {
            throw new EsAuditClientException("bulk index failed for index " + index, e);
        }
        if (response.hasFailures()) {
            throw new EsAuditClientException("bulk index failed: " + response.buildFailureMessage());
        }
    }

    @Override
    public long deleteByCreatedAtBefore(String index, long cutoffEpochMillis, int maxDocs) {
        return deleteByCreatedAtBeforeDetailed(index, cutoffEpochMillis, maxDocs).getDeleted();
    }

    @Override
    public EsDeleteResult deleteByCreatedAtBeforeDetailed(String index, long cutoffEpochMillis, int maxDocs) {
        DeleteByQueryRequest request = new DeleteByQueryRequest(index)
                .setQuery(QueryBuilders.rangeQuery("createdAt").lt(cutoffEpochMillis))
                .setAbortOnVersionConflict(false);
        if (maxDocs > 0) {
            request.setMaxDocs(maxDocs);
        }
        BulkByScrollResponse response;
        try {
            response = client.deleteByQuery(request, RequestOptions.DEFAULT);
        } catch (IOException e) {
            throw new EsAuditClientException("delete by query failed for index " + index, e);
        } catch (RuntimeException e) {
            throw new EsAuditClientException("delete by query failed for index " + index, e);
        }
        if (response.isTimedOut()) {
            throw new EsAuditClientException("delete by query timed out for index " + index
                    + ", deleted=" + response.getDeleted());
        }
        if (!response.getBulkFailures().isEmpty()) {
            throw new EsAuditClientException("delete by query had bulk failures for index " + index
                    + ": " + describeBulkFailures(response.getBulkFailures()));
        }
        if (!response.getSearchFailures().isEmpty()) {
            throw new EsAuditClientException("delete by query had search failures for index " + index
                    + ": " + describeSearchFailures(response.getSearchFailures()));
        }
        return new EsDeleteResult(response.getDeleted(), response.getVersionConflicts());
    }

    private static String describeBulkFailures(List<BulkItemResponse.Failure> failures) {
        StringBuilder message = new StringBuilder();
        int count = 0;
        for (BulkItemResponse.Failure failure : failures) {
            if (count > 0) {
                message.append("; ");
            }
            message.append(failure.getIndex()).append('/').append(failure.getId())
                    .append(": ").append(failure.getMessage());
            if (++count >= 3) {
                break;
            }
        }
        return message.toString();
    }

    private static String describeSearchFailures(List<ScrollableHitSource.SearchFailure> failures) {
        StringBuilder message = new StringBuilder();
        int count = 0;
        for (ScrollableHitSource.SearchFailure failure : failures) {
            if (count > 0) {
                message.append("; ");
            }
            message.append(failure.getReason());
            if (++count >= 3) {
                break;
            }
        }
        return message.toString();
    }

    @Override
    public boolean indexExists(String index) {
        try {
            return client.indices().exists(new GetIndexRequest(index), RequestOptions.DEFAULT);
        } catch (IOException e) {
            throw new EsAuditClientException("check index existence failed for index " + index, e);
        } catch (RuntimeException e) {
            throw new EsAuditClientException("check index existence failed for index " + index, e);
        }
    }

    @Override
    public void createIndex(String index, String createIndexBody) {
        CreateIndexRequest request = new CreateIndexRequest(index).source(createIndexBody, XContentType.JSON);
        try {
            client.indices().create(request, RequestOptions.DEFAULT);
        } catch (IOException e) {
            throw new EsAuditClientException("create index failed for index " + index, e);
        } catch (RuntimeException e) {
            if (isAlreadyExists(e)) {
                return;
            }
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

    private static boolean isAlreadyExists(Throwable e) {
        String message = e.getMessage();
        if (message == null) {
            return false;
        }
        return message.contains("resource_already_exists_exception") || message.contains("already exists");
    }
}
