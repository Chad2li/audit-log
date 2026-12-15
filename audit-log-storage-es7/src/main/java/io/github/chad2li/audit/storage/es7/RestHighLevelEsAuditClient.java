package io.github.chad2li.audit.storage.es7;

import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditClientException;
import io.github.chad2li.audit.storage.es.EsAuditDocument;
import io.github.chad2li.audit.storage.es.EsDeleteResult;
import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.bulk.BulkRequest;
import org.elasticsearch.action.bulk.BulkResponse;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.index.query.QueryBuilders;
import org.elasticsearch.index.reindex.BulkByScrollResponse;
import org.elasticsearch.index.reindex.DeleteByQueryRequest;
import org.elasticsearch.index.reindex.ScrollableHitSource;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.RestHighLevelClient;
import org.elasticsearch.client.indices.CreateIndexRequest;
import org.elasticsearch.client.indices.GetIndexRequest;
import org.elasticsearch.xcontent.XContentType;

import java.io.IOException;
import java.util.List;

/** 基于 ES 7 {@code RestHighLevelClient} 的实现。 */
public class RestHighLevelEsAuditClient implements EsAuditClient {
    private final RestHighLevelClient client;

    public RestHighLevelEsAuditClient(RestHighLevelClient client) {
        this.client = client;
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

    private static boolean isAlreadyExists(Throwable e) {
        String message = e.getMessage();
        if (message == null) {
            return false;
        }
        return message.contains("resource_already_exists_exception") || message.contains("already exists");
    }
}
