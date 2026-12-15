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
import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditClientException;
import io.github.chad2li.audit.storage.es.EsAuditDocument;
import io.github.chad2li.audit.storage.es.EsDeleteResult;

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

    private static boolean isAlreadyExists(ElasticsearchException e) {
        ErrorCause error = e.error();
        if (error != null && "resource_already_exists_exception".equals(error.type())) {
            return true;
        }
        String message = e.getMessage();
        return message != null && message.contains("resource_already_exists_exception");
    }
}
