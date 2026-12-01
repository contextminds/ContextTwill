"""Observe existing task interfaces only; uncertainty never establishes completion."""

import time


def observe_php(c, id):
    task = c.tasks[id]
    try:
        listing = c.api.call("listMappingTasks", params={"scope": c.scope, "limit": 1000}).json()
        row = next((row for row in listing["tasks"] if row["taskId"] == id), None)
        response = c.api.call("getMappingResult", params={"task-id": id}, expected=(200, 404, 500), validate=False)
        payload = response.json()
        c.report.log("task-progress", task=id, queue=row, http=response.status_code, result=payload)
        task["result"] = payload
        if response.status_code == 500 or payload.get("state") in ("error", "failed"):
            task["failure"] = "Extraction/result error (HTTP " + str(response.status_code) + ")"
        if row and row["state"] in ("completed", "failed") and row.get("finishedAt"):
            task["terminal"] = True
            task["graph"] = row.get("graphId") or task.get("graph")
            if task.get("graph"):
                c.own("graph", task["graph"])
                if id in c.report.data["ledger"]["tasks"]:
                    c.report.data["ledger"]["tasks"][id]["graph"] = task["graph"]
            if row["state"] == "failed":
                task["failure"] = task.get("failure") or "PHP queue task failed"
            elif response.status_code != 200 or payload.get("state") != "finished":
                task["failure"] = task.get("failure") or "Completed queue task has no successful result"
    except Exception as error:
        c.report.log("task-status-unavailable", task=id, message=str(error))
    return task["terminal"]


def observe_direct(c, id):
    task = c.tasks[id]
    try:
        response = c.api.call("createGraphStatus", params={"taskId": id}, expected=(200, 404, 500), validate=False)
        payload = response.json()
        c.report.log("task-progress", task=id, http=response.status_code, result=payload)
        task["result"] = payload
        if response.status_code == 200 and payload.get("result") is not None:
            task["terminal"] = True
        elif (response.status_code == 500 and isinstance(payload, dict)
              and isinstance(payload.get("code"), str) and isinstance(payload.get("message"), str)):
            # Existing backend result retrieval consumes terminal extraction errors.
            # Record the failure; do not poll a PHP-owned upstream ID here.
            task["terminal"] = True
            task["failure"] = "Direct extraction result returned HTTP 500"
        elif response.status_code == 500:
            task["failure"] = "Result-fetch HTTP 500 without the documented error envelope; completion unknown"
    except Exception as error:
        c.report.log("task-status-unavailable", task=id, message=str(error))
    return task["terminal"]


def await_task(c, id, drain=False):
    last_heartbeat = time.monotonic() - 30
    started = time.monotonic()
    while not c.tasks[id]["terminal"]:
        (observe_php if c.tasks[id]["kind"] == "php" else observe_direct)(c, id)
        if c.tasks[id].get("failure") and not drain:
            raise AssertionError(c.tasks[id]["failure"])
        if time.monotonic() - last_heartbeat >= 30:
            c.report.log("waiting", task=id, elapsedSeconds=round(time.monotonic() - started))
            last_heartbeat = time.monotonic()
        if not c.tasks[id]["terminal"]:
            c.sleep(5)
    if c.tasks[id].get("failure") and not drain:
        raise AssertionError(c.tasks[id]["failure"])
    return c.tasks[id].get("result")


def drain(c):
    """No overall deadline. Preserve data when an operation has no observable ID."""
    for id in c.tasks:
        await_task(c, id, drain=True)
    while c.uncertain:
        c.report.log("unobservable-work", operations=sorted(c.uncertain),
                     message="Completion cannot be established; data retained. No automatic resubmission.")
        c.report.save()
        c.sleep(30)
