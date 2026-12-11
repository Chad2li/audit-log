package io.github.chad2li.audit.storage.es8;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.Conflicts;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.ErrorCause;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.DeleteByQueryRequest;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.json.JsonData;
import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditClientException;
import io.github.chad2li.audit.storage.es.EsAuditDocument;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

/** 基于 ES 8 {@code ElasticsearchClient} 的实现。 */
public class ElasticsearchJavaEsAuditClient implements EsAuditClient {
    private static final int MAX_REASONS = 3;

    private final ElasticsearchClient client;

    public ElasticsearchJavaEsAuditClient(ElasticsearchClient client) {
        this.client = client;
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
        try {
            BulkResponse response = client.bulk(builder.build());
            if (response.errors()) {
                throw new EsAuditClientException("bulk index failed: " + failureReasons(response));
            }
        } catch (IOException e) {
            throw new EsAuditClientException("bulk index failed for index " + index, e);
        }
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
        DeleteByQueryRequest.Builder builder = new DeleteByQueryRequest.Builder()
                .index(index)
                .query(q -> q.range(r -> r.field("createdAt").lt(JsonData.of(cutoffEpochMillis))))
                .conflicts(Conflicts.Proceed);
        if (maxDocs > 0) {
            builder.maxDocs((long) maxDocs);
        }
        try {
            Long deleted = client.deleteByQuery(builder.build()).deleted();
            return deleted == null ? 0L : deleted;
        } catch (IOException e) {
            throw new EsAuditClientException("delete by query failed for index " + index, e);
        }
    }

    @Override
    public boolean indexExists(String index) {
        try {
            return client.indices().exists(e -> e.index(index)).value();
        } catch (IOException e) {
            throw new EsAuditClientException("check index existence failed for index " + index, e);
        }
    }

    @Override
    public void createIndex(String index, String createIndexBody) {
        try {
            client.indices().create(c -> c.index(index).withJson(new StringReader(createIndexBody)));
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
        ErrorCause error = e.error();
        if (error != null && "resource_already_exists_exception".equals(error.type())) {
            return true;
        }
        String message = e.getMessage();
        return message != null && message.contains("resource_already_exists_exception");
    }
}
