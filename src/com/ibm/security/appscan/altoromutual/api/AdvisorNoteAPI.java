package com.ibm.security.appscan.altoromutual.api;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import javax.servlet.http.HttpServletRequest;
import javax.ws.rs.Consumes;
import javax.ws.rs.GET;
import javax.ws.rs.POST;
import javax.ws.rs.Path;
import javax.ws.rs.Produces;
import javax.ws.rs.core.Context;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import org.apache.wink.json4j.JSONArray;
import org.apache.wink.json4j.JSONException;
import org.apache.wink.json4j.JSONObject;

import com.ibm.security.appscan.altoromutual.model.User;

/**
 * Internal Service 10: Portfolio Advisor Notes API.
 * <ul>
 * <li>GET /api/internal/advisor-notes</li>
 * <li>POST /api/internal/advisor-notes</li>
 * </ul>
 */
@Path("/internal/advisor-notes")
public class AdvisorNoteAPI extends AltoroAPI {

	private static final AtomicLong NOTE_SEQ = new AtomicLong(100L);
	private static final ConcurrentHashMap<String, List<JSONObject>> NOTES_BY_USER = new ConcurrentHashMap<String, List<JSONObject>>();

	@GET
	@Produces(MediaType.APPLICATION_JSON)
	public Response listNotes(@Context HttpServletRequest request) {
		User user = InternalApiSupport.resolveUser(request);
		if (user == null) {
			return InternalApiSupport.error(Response.Status.UNAUTHORIZED, "Unable to resolve the authenticated user");
		}
		try {
			List<JSONObject> notes = NOTES_BY_USER.get(user.getUsername());
			JSONArray items = new JSONArray();
			if (notes != null) {
				synchronized (notes) {
					for (JSONObject note : notes) {
						items.add(note);
					}
				}
			}
			JSONObject body = new JSONObject();
			body.put("count", items.length());
			body.put("notes", items);
			return InternalApiSupport.ok(body);
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to list advisor notes");
		}
	}

	@POST
	@Consumes(MediaType.APPLICATION_JSON)
	@Produces(MediaType.APPLICATION_JSON)
	public Response addNote(String bodyJson, @Context HttpServletRequest request) {
		User user = InternalApiSupport.resolveUser(request);
		if (user == null) {
			return InternalApiSupport.error(Response.Status.UNAUTHORIZED, "Unable to resolve the authenticated user");
		}
		if (bodyJson == null || bodyJson.trim().length() == 0) {
			return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Request body is required");
		}
		try {
			JSONObject payload = new JSONObject(bodyJson);
			String subject = payload.optString("subject", "").trim();
			String noteText = payload.optString("note", "").trim();
			if (subject.length() == 0 || noteText.length() == 0) {
				return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Both 'subject' and 'note' are required");
			}

			JSONObject entry = new JSONObject();
			entry.put("noteId", "NOTE-" + NOTE_SEQ.incrementAndGet());
			entry.put("username", user.getUsername());
			entry.put("subject", subject);
			entry.put("note", noteText);
			entry.put("createdAt", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'").format(new Date()));

			List<JSONObject> userNotes = NOTES_BY_USER.get(user.getUsername());
			if (userNotes == null) {
				List<JSONObject> created = new ArrayList<JSONObject>();
				List<JSONObject> existing = NOTES_BY_USER.putIfAbsent(user.getUsername(), created);
				userNotes = existing != null ? existing : created;
			}
			synchronized (userNotes) {
				userNotes.add(entry);
			}
			return InternalApiSupport.created(entry);
		} catch (JSONException e) {
			return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Invalid JSON payload");
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to save advisor note");
		}
	}
}
