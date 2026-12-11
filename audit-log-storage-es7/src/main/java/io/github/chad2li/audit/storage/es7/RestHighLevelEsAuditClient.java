package io.github.chad2li.audit.storage.es7;

import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditClientException;
import io.github.chad2li.audit.storage.es.EsAuditDocument;
import org.elasticsearch.ElasticsearchException;
import org.elasticsearch.action.bulk.BulkRequest;
import org.elasticsearch.action.bulk.BulkResponse;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.RestHighLevelClient;
import org.elasticsearch.client.indices.CreateIndexRequest;
import org.elasticsearch.client.indices.GetIndexRequest;
import org.elasticsearch.common.xcontent.XContentType;
import org.elasticsearch.index.query.QueryBuilders;
import org.elasticsearch.index.reindex.DeleteByQueryRequest;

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
        try {
            BulkResponse response = client.bulk(request, RequestOptions.DEFAULT);
            if (response.hasFailures()) {
                throw new EsAuditClientException("bulk index failed: " + response.buildFailureMessage());
            }
        } catch (IOException e) {
            throw new EsAuditClientException("bulk index failed for index " + index, e);
        } catch (ElasticsearchException e) {
            throw new EsAuditClientException("bulk index failed for index " + index, e);
        }
    }

    @Override
    public long deleteByCreatedAtBefore(String index, long cutoffEpochMillis, int maxDocs) {
        DeleteByQueryRequest request = new DeleteByQueryRequest(index)
                .setQuery(QueryBuilders.rangeQuery("createdAt").lt(cutoffEpochMillis))
                .setAbortOnVersionConflict(false);
        if (maxDocs > 0) {
            request.setMaxDocs(maxDocs);
        }
        try {
            return client.deleteByQuery(request, RequestOptions.DEFAULT).getDeleted();
        } catch (IOException e) {
            throw new EsAuditClientException("delete by query failed for index " + index, e);
        } catch (ElasticsearchException e) {
            throw new EsAuditClientException("delete by query failed for index " + index, e);
        }
    }

    @Override
    public boolean indexExists(String index) {
        try {
            return client.indices().exists(new GetIndexRequest(index), RequestOptions.DEFAULT);
        } catch (IOException e) {
            throw new EsAuditClientException("check index existence failed for index " + index, e);
        } catch (ElasticsearchException e) {
            throw new EsAuditClientException("check index existence failed for index " + index, e);
        }
    }

    @Override
    public void createIndex(String index, String createIndexBody) {
        CreateIndexRequest request = new CreateIndexRequest(index).source(createIndexBody, XContentType.JSON);
        try {
            client.indices().create(request, RequestOptions.DEFAULT);
        } catch (ElasticsearchException e) {
            if (isAlreadyExists(e)) {
                return;
            }
            throw new EsAuditClientException("create index failed for index " + index, e);
        } catch (IOException e) {
            throw new EsAuditClientException("create index failed for index " + index, e);
        }
    }

    private static boolean isAlreadyExists(ElasticsearchException e) {
        String message = e.getMessage();
        if (message == null) {
            return false;
        }
        return message.contains("resource_already_exists_exception") || message.contains("already exists");
    }
}
