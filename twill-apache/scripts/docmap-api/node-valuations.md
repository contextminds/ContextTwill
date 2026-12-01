# Node Valuation Structure

Overview of the `$valuations` array created for each entity node in `DocumentMapper::generateTurtleFromLlmJson()` in `document_mapper.php`.

```mermaid
flowchart TD
    entityNode["Node<br/>RKnownObject"] -->|"can have multiple"| valuation["Valuation<br/>blank node from valuations array"]

    valuation -->|"type"| noteType["http://rknown.com/RKnownNote<br/>subtype = predicate_uri local part"]
    valuation -->|"type"| statusType["http://rknown.com/RKnownNote/Status<br/>status kind = group"]

    subgraph notePredicates["RKnownNote subtypes by predicate_uri"]
        description["description"]
        initialDescription["initialDescription"]
        statusChangedReason["statusChangedReason"]
        summaryDiff["summaryDiff"]
        summaryUpdate["summaryUpdate"]
    end

    noteType --> description
    noteType --> initialDescription
    noteType --> statusChangedReason
    noteType --> summaryDiff
    noteType --> summaryUpdate

    subgraph statusGroups["RKnownNote/Status groups<br/>only one Status per group"]
        summary["summary"]
        dateOfOrigin["dateOfOrigin"]
        refersToTime["refersToTime"]
        deadline["deadline"]
    end

    statusType --> summary
    statusType --> dateOfOrigin
    statusType --> refersToTime
    statusType --> deadline

    newNode["New Node"] --> desc["entity.desc[]<br/>joined description text"]
    desc --> newSummary["Status: summary<br/>stores current description"]
    desc --> newInitial["RKnownNote: initialDescription<br/>stores original description"]

    updatedNode["Updated Node"] --> metadataSummary["metadata.summary<br/>updated description"]
    metadataSummary --> overwriteSummary["Status: summary<br/>overwritten with updated description"]
    metadataSummary --> createSummaryUpdate["RKnownNote: summaryUpdate<br/>new valuation for the update"]
    updatedNode --> metadataDiff["metadata.summaryDiff"]
    metadataDiff --> createSummaryDiff["RKnownNote: summaryDiff<br/>new valuation for the diff"]
```

Predicate URI local parts used above:

- `description`: `http://purl.org/dc/terms/description`
- `initialDescription`: `http://rknown.com/data/DataProperty/initialDescription`
- `statusChangedReason`: `http://rknown.com/data/DataProperty/statusChangedReason`
- `summaryDiff`: `http://rknown.com/data/DataProperty/summaryDiff`
- `summaryUpdate`: `http://rknown.com/data/DataProperty/summaryUpdate`

Serialization note: every valuation blank node is emitted with RDF type `http://rknown.com/RKnownNote`; status valuations also receive RDF type `http://rknown.com/RKnownNote/Status`.
