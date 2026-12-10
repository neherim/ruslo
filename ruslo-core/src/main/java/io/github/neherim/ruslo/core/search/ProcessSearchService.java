package io.github.neherim.ruslo.core.search;

import io.github.neherim.ruslo.core.api.view.ProcessQuery;
import io.github.neherim.ruslo.core.api.view.ProcessTypeCounts;
import io.github.neherim.ruslo.core.definition.ProcessDefinitionRegistry;
import io.github.neherim.ruslo.core.spi.Database;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Process search queries and counts by type. */
public class ProcessSearchService {
    private final ProcessInstanceSearchDao processInstanceSearchDao;

    public ProcessSearchService(
            Database database,
            ProcessDefinitionRegistry processDefinitionRegistry
    ) {
        this.processInstanceSearchDao = new ProcessInstanceSearchDao(database, processDefinitionRegistry);
    }

    /** Returns a new process search query. */
    public ProcessQuery processes() {
        return new DefaultProcessQuery(processInstanceSearchDao);
    }

    /** Reads the process revision without loading process details. */
    public Optional<Long> findRevision(UUID processId) {
        return processInstanceSearchDao.findRevision(processId);
    }

    /**
     * Counts incomplete processes per type, ordered by type name.
     *
     * @param overdueAt an {@code ACTIVE} process with {@code nextRunAt} at or before this moment counts as overdue
     */
    public List<ProcessTypeCounts> countIncompleteByType(Instant overdueAt) {
        return processInstanceSearchDao.countIncompleteByType(overdueAt);
    }

}
