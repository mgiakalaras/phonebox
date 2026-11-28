package net.oxog.phonebox.lite;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;

/**
 * The forecast from Open-Meteo for the place set on the computer (Settings › weather), fetched by the tablet itself
 * like the full app does: the agent does not proxy over Wi-Fi. HTTPS first (with roots KitKat lacks), plain HTTP as
 * a last resort for devices whose TLS is too old for the service.
 */
final class Weather {
    static final class Now {
        double temp, feels;
        int code;
        boolean day;
        Double hi, lo;
        Double humidity, wind; // %, km/h
        long at;
        final java.util.List<Day> days = new java.util.ArrayList<Day>();
    }

    /** One day of the 10-day forecast. */
    static final class Day {
        String date; // yyyy-MM-dd, in the place's time zone
        int code;
        Double max, min, wind;
        Integer rain; // highest chance of rain that day, %
        String sunrise, sunset; // "07:12"
    }

    private Weather() {}

    static Now fetch(Context context, double lat, double lon) throws Exception {
        String q = String.format(Locale.US,
            "api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                + "&current=temperature_2m,apparent_temperature,weather_code,is_day,relative_humidity_2m,wind_speed_10m"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,"
                + "wind_speed_10m_max,sunrise,sunset&timezone=auto&forecast_days=10", lat, lon);
        String body;
        try {
            body = get("https://" + q, context);
        } catch (IOException e) {
            body = get("http://" + q, null);
        }
        JSONObject j = new JSONObject(body);
        JSONObject c = j.getJSONObject("current");
        Now n = new Now();
        n.temp = c.getDouble("temperature_2m");
        n.feels = c.optDouble("apparent_temperature", n.temp);
        n.code = c.optInt("weather_code", -1);
        n.day = c.optInt("is_day", 1) == 1;
        if (!c.isNull("relative_humidity_2m")) n.humidity = c.optDouble("relative_humidity_2m");
        if (!c.isNull("wind_speed_10m")) n.wind = c.optDouble("wind_speed_10m");
        JSONObject d = j.optJSONObject("daily");
        if (d != null) {
            JSONArray time = d.optJSONArray("time"), codes = d.optJSONArray("weather_code"),
                hi = d.optJSONArray("temperature_2m_max"), lo = d.optJSONArray("temperature_2m_min"),
                rain = d.optJSONArray("precipitation_probability_max"), wind = d.optJSONArray("wind_speed_10m_max"),
                rise = d.optJSONArray("sunrise"), set = d.optJSONArray("sunset");
            int count = time == null ? 0 : time.length();
            for (int i = 0; i < count; i++) {
                Day day = new Day();
                day.date = time.optString(i);
                day.code = codes == null || codes.isNull(i) ? -1 : codes.optInt(i);
                day.max = num(hi, i);
                day.min = num(lo, i);
                day.wind = num(wind, i);
                Double r = num(rain, i);
                day.rain = r == null ? null : (int) Math.round(r);
                day.sunrise = clock(rise, i);
                day.sunset = clock(set, i);
                n.days.add(day);
            }
            if (!n.days.isEmpty()) { n.hi = n.days.get(0).max; n.lo = n.days.get(0).min; }
        }
        n.at = System.currentTimeMillis();
        return n;
    }

    private static Double num(JSONArray a, int i) {
        if (a == null || i >= a.length() || a.isNull(i)) return null;
        double v = a.optDouble(i, Double.NaN);
        return Double.isNaN(v) ? null : v;
    }

    /** "2026-11-28T07:12" → "07:12". */
    private static String clock(JSONArray a, int i) {
        if (a == null || i >= a.length() || a.isNull(i)) return null;
        String s = a.optString(i);
        int t = s.indexOf('T');
        return t >= 0 && s.length() >= t + 6 ? s.substring(t + 1, t + 6) : null;
    }

    private static String get(String url, Context context) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            if (c instanceof HttpsURLConnection && context != null) ((HttpsURLConnection) c).setSSLSocketFactory(Tls.publicWeb(context));
            c.setConnectTimeout(6000);
            c.setReadTimeout(8000);
            c.setRequestProperty("Accept-Encoding", "identity");
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            return new String(Agent.readAll(c.getInputStream(), 256 * 1024), "UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /** WMO weather codes in words (the ones Open-Meteo uses). */
    static String text(int code) {
        switch (code) {
            case 0: return "Clear";
            case 1: return "Mainly clear";
            case 2: return "Partly cloudy";
            case 3: return "Overcast";
            case 45: case 48: return "Fog";
            case 51: case 53: case 55: return "Drizzle";
            case 56: case 57: return "Freezing drizzle";
            case 61: return "Light rain";
            case 63: return "Rain";
            case 65: return "Heavy rain";
            case 66: case 67: return "Freezing rain";
            case 71: return "Light snow";
            case 73: return "Snow";
            case 75: return "Heavy snow";
            case 77: return "Snow grains";
            case 80: case 81: return "Showers";
            case 82: return "Heavy showers";
            case 85: case 86: return "Snow showers";
            case 95: return "Thunderstorm";
            case 96: case 99: return "Thunderstorm, hail";
            default: return "—";
        }
    }

    /** Which picture {@link WeatherIcon} draws. */
    static int kind(int code) {
        if (code == 0 || code == 1) return WeatherIcon.CLEAR;
        if (code == 2) return WeatherIcon.PARTLY;
        if (code == 3) return WeatherIcon.CLOUD;
        if (code == 45 || code == 48) return WeatherIcon.FOG;
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return WeatherIcon.SNOW;
        if (code >= 95) return WeatherIcon.STORM;
        if (code >= 51) return WeatherIcon.RAIN;
        return WeatherIcon.CLOUD;
    }
}
