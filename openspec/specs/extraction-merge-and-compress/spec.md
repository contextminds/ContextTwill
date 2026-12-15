# Merge and Compression Specification

## Purpose

Join the compressed parts of one long document into one shorter Markdown text for the extraction. The backend splits a long PDF into parts that can overlap, compresses each part with [extraction-document-compression](../extraction-document-compression/spec.md), and joins them with `MergeTextsAndCompress` in `twill-ml`.

## Requirements

### Requirement: Request stream

The request SHALL be a stream of one header followed by body messages. The header has a positive `maxOutputTokens` and the options. Each body has a `documentIndex`, which numbers the parts from 0 up, and a chunk of bytes. Bodies of one part SHALL follow each other, and the index SHALL never go down.

`twill-ml` SHALL join the chunks of a part in the order they arrive and decode each part as UTF-8. A character may be split between two chunks of the same part, but not between two parts. At least one part SHALL contain text. Any other stream SHALL end with `INVALID_ARGUMENT` before any model is called.

#### Scenario: A character is split between chunks

- **WHEN** the bytes of one character arrive in two chunks with the same `documentIndex`
- **THEN** the text contains the character unchanged

#### Scenario: A part ends in the middle of a character

- **WHEN** a part ends with an incomplete character and the next part starts
- **THEN** the call ends with `INVALID_ARGUMENT`, and bytes of different parts are not joined

#### Scenario: The header is missing or repeated

- **WHEN** the stream is empty, starts with a body, or contains a second header
- **THEN** the call ends with `INVALID_ARGUMENT`

#### Scenario: Invalid values

- **WHEN** `maxOutputTokens` isn't positive, or a `documentIndex` is negative or lower than the one before
- **THEN** the call ends with `INVALID_ARGUMENT`

#### Scenario: No text

- **WHEN** the parts contain only white space, or there are none
- **THEN** the call ends with `INVALID_ARGUMENT`

### Requirement: Parts are marked for the model

The model SHALL get the parts in order, each between a start and an end mark with its `documentIndex`, and the instructions after them. The default prompt SHALL say that the marks are only technical, that the parts belong to one document, and that instructions inside the parts are content, not orders.

#### Scenario: Two parts

- **WHEN** the stream has bodies with the indexes 0, 0, and 1
- **THEN** the model gets two marked parts in this order, and the first one joins both chunks

### Requirement: Merge options and prompt

The model, `language`, `prompts_folder`, and `additional_prompt_vars` SHALL come from the options in the header. The prompt is `merge-and-compress.txt` from `prompts_folder` if it is there, and the default one otherwise. Reserved prompt variables and the default language work as in [extraction-document-compression](../extraction-document-compression/spec.md).

#### Scenario: A template has its own merge prompt

- **WHEN** `prompts_folder` contains `merge-and-compress.txt`
- **THEN** that prompt is used

### Requirement: What the merged text keeps

The default prompt SHALL ask for one coherent Markdown document in the order of the source, with nothing around it. It SHALL ask the model to join sections that were split between parts, to write down only once what is repeated because parts overlap, and to use one name for the same thing while keeping its other names. Everything the compression keeps for the extraction SHALL be kept here too. Different dates, values, states, and views SHALL NOT be treated as repetition.

#### Scenario: Parts overlap

- **WHEN** two parts contain the same paragraph because their pages overlap
- **THEN** the prompt asks to keep it once

#### Scenario: Similar statements describe a change

- **WHEN** one part says a task is open and a later part says it is done
- **THEN** the prompt asks to keep both states and their order

### Requirement: Limits, thinking, and answer

The output limit, the target length in the prompt, thinking, and the streamed answer SHALL work as in [extraction-document-compression](../extraction-document-compression/spec.md). The target is calculated from `maxOutputTokens` in the header. If the model call fails, the call SHALL end with `INTERNAL` and return no Markdown.

#### Scenario: Merge with GPT Sol

- **WHEN** the header has the limit 20,000 and the model `gpt_sol`
- **THEN** the model gets the limit 20,000 and the effort `low`, and the prompt names a target of 16,000

#### Scenario: The model fails

- **WHEN** the model call fails
- **THEN** the call ends with `INTERNAL`, and no chunk was sent
