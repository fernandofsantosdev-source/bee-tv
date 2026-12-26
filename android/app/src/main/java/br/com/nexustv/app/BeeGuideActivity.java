package br.com.nexustv.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Guia EPG nativo: canais a esquerda, programacao agora/a seguir a
 * direita com barra de progresso. OK no canal assiste em tela cheia.
 */
public class BeeGuideActivity extends Activity {
    private int accent;
    private String appliedTheme;
    private int accent2;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private List<BeeNativeStore.Item> channels = new ArrayList<>();
    private List<BeeNativeStore.Item> filtered = new ArrayList<>();
    private BeeNativeStore.Snapshot snapshot;
    private ChannelAdapter adapter;
    private RecyclerView guideList;
    private LinearLayout programsBox;
    private TextView channelTitle;
    private TextView channelMeta;
    private ProgressBar loading;
    private Runnable pendingPrograms;
    private String query = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        accent = BeeTheme.accent(this);
        accent2 = BeeTheme.accent2(this);
        appliedTheme = BeeTheme.id(this);
        setContentView(buildLayout());
        new Thread(() -> {
            snapshot = BeeNativeStore.snapshot(this, true);
            channels = snapshot.liveItems;
            handler.post(() -> {
                loading.setVisibility(View.GONE);
                applyFilter();
            });
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (appliedTheme != null && !appliedTheme.equals(BeeTheme.id(this))) {
            recreate();
            overridePendingTransition(0, 0);
        }
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, float radius, int stroke, int strokeW) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (strokeW > 0) d.setStroke(dp(strokeW), stroke);
        return d;
    }

    private GradientDrawable accentGradient(float radius) {
        GradientDrawable d = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR, BeeTheme.isLight(this) ? new int[]{0xFFFFFFFF, 0xFFF0F0F4} : new int[]{accent, BeeTheme.blend(accent, 0.28)});
        d.setCornerRadius(dp(radius));
        return d;
    }

    private TextView text(String value, int color, float size, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(color);
        v.setTextSize(size);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    private View buildLayout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(new BeeBackdrop(this));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(14), dp(20), dp(12));


        TextView title = text("GUIA", accent, 22, true);
        title.setLetterSpacing(0.18f);
        title.setPadding(0, 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        EditText search = new EditText(this);
        search.setHint("Pesquisar canal…");
        search.setHintTextColor(BeeTheme.muted(this));
        search.setTextColor(BeeTheme.text(this));
        search.setTextSize(15);
        search.setSingleLine(true);
        search.setBackground(BeeTheme.surfaceGradient(this, 99,
            getResources().getDisplayMetrics().density));
        search.setPadding(dp(22), dp(12), dp(22), dp(12));
        search.setNextFocusDownId(9301);
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                applyFilter();
            }
        });
        header.addView(search, new LinearLayout.LayoutParams(
            dp(330), ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(header);

        View divider = new View(this);
        divider.setBackgroundColor(BeeTheme.border(this));
        root.addView(divider, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);

        android.widget.FrameLayout listWrap = new android.widget.FrameLayout(this);
        GradientDrawable guideBg = new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{BeeTheme.surface(this), BeeTheme.bgBottom(this)});
        listWrap.setBackground(guideBg);
        RecyclerView list = new RecyclerView(this);
        guideList = list;
        list.setId(9301);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setPadding(dp(10), dp(10), dp(10), dp(10));
        adapter = new ChannelAdapter();
        list.setAdapter(adapter);
        listWrap.addView(list, new android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        loading = new ProgressBar(this);
        listWrap.addView(loading, new android.widget.FrameLayout.LayoutParams(
            dp(48), dp(48), Gravity.CENTER));
        body.addView(listWrap, new LinearLayout.LayoutParams(
            dp(390), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(dp(26), dp(20), dp(26), dp(18));
        channelTitle = text("Escolhe um canal", BeeTheme.text(this), 25, true);
        channelTitle.setMaxLines(1);
        channelTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        right.addView(channelTitle);
        channelMeta = text("OK assiste em tela cheia", accent2, 14, true);
        channelMeta.setPadding(0, dp(5), 0, dp(16));
        right.addView(channelMeta);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);
        programsBox = new LinearLayout(this);
        programsBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(programsBox);
        right.addView(scroll, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        body.addView(right, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        root.addView(body, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private void applyFilter() {
        filtered = new ArrayList<>();
        for (BeeNativeStore.Item channel : channels) {
            if (query.isEmpty()
                    || channel.name.toLowerCase(Locale.ROOT).contains(query)
                    || channel.category.toLowerCase(Locale.ROOT).contains(query)) {
                filtered.add(channel);
            }
        }
        adapter.notifyDataSetChanged();
        if (guideList != null) guideList.post(() -> {
            RecyclerView.ViewHolder vh = guideList.findViewHolderForAdapterPosition(0);
            // Foco inicial na lista de canais, nao na caixa de pesquisa.
            if (vh != null && (getCurrentFocus() == null
                    || getCurrentFocus() instanceof EditText)) {
                vh.itemView.requestFocus();
            }
        });
        if (!filtered.isEmpty()) {
            showPrograms(filtered.get(0));
        } else {
            channelTitle.setText(channels.isEmpty()
                ? "Nenhum canal ainda" : "Nada encontrado");
            channelMeta.setText(channels.isEmpty()
                ? "Atualiza o conteúdo na home ou entra com tua conta."
                : "Tenta outro nome de canal.");
            programsBox.removeAllViews();
        }
    }

    private void schedulePrograms(BeeNativeStore.Item channel) {
        if (pendingPrograms != null) handler.removeCallbacks(pendingPrograms);
        pendingPrograms = () -> showPrograms(channel);
        handler.postDelayed(pendingPrograms, 250);
    }

    private void showPrograms(BeeNativeStore.Item channel) {
        channelTitle.setText(channel.name);
        channelMeta.setText(channel.category + "  •  OK assiste em tela cheia");
        programsBox.removeAllViews();
        List<String[]> programs = snapshot != null && channel.tvgId != null
            ? snapshot.epg.get(channel.tvgId) : null;
        long now = System.currentTimeMillis();
        List<String[]> upcoming = new ArrayList<>();
        if (programs != null) {
            for (String[] program : programs) {
                try {
                    if (Long.parseLong(program[2]) > now) upcoming.add(program);
                } catch (Exception ignored) {}
            }
            upcoming.sort((a, b) -> Long.compare(
                Long.parseLong(a[1]), Long.parseLong(b[1])));
        }
        if (upcoming.isEmpty()) {
            TextView empty = text("Guia não disponível para este canal.",
                BeeTheme.muted(this), 16, false);
            empty.setPadding(0, dp(10), 0, 0);
            programsBox.addView(empty);
            return;
        }
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.ROOT);
        upcoming = BeeCatalogActivity.dedupePrograms(upcoming, now);
        int shown = 0;
        for (String[] program : upcoming) {
            if (shown >= 8) break;
            long start = Long.parseLong(program[1]);
            long stop = Long.parseLong(program[2]);
            boolean isNow = start <= now && now < stop;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(18), dp(11), dp(18), dp(11));
            row.setBackground(rounded(
                isNow ? BeeTheme.surface2(this) : BeeTheme.surface(this),
                12, isNow ? accent : Color.parseColor("#2A2A2A"), isNow ? 1 : 1));
            TextView line = text(
                (isNow ? "AGORA   " : "A SEGUIR   ")
                    + fmt.format(new Date(start)) + " – " + fmt.format(new Date(stop))
                    + "   " + program[0],
                isNow ? accent2 : BeeTheme.text(this), 16, isNow);
            line.setMaxLines(2);
            line.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(line);
            if (isNow && stop > start) {
                ProgressBar bar = new ProgressBar(this, null,
                    android.R.attr.progressBarStyleHorizontal);
                bar.setMax(100);
                bar.setProgress((int) Math.min(100,
                    Math.max(0, (now - start) * 100 / (stop - start))));
                bar.setProgressTintList(
                    android.content.res.ColorStateList.valueOf(accent));
                bar.setProgressBackgroundTintList(
                    android.content.res.ColorStateList.valueOf(
                        Color.parseColor("#333333")));
                LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
                barLp.topMargin = dp(10);
                row.addView(bar, barLp);
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(10);
            programsBox.addView(row, rowLp);
            shown++;
        }
    }

    private void play(BeeNativeStore.Item channel) {
        if (channel.url == null || channel.url.isEmpty()) {
            Toast.makeText(this, "Este canal não tem endereço de reprodução.",
                Toast.LENGTH_LONG).show();
            return;
        }
        Intent intent = new Intent(this, BeePlayerActivity.class);
        intent.putExtra("url", channel.url);
        intent.putExtra("title", channel.name);
        intent.putExtra("poster", channel.logo);
        intent.putExtra("accent", BeeTheme.accentHex(this));
        intent.putExtra("accent2", BeeTheme.accent2Hex(this));
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(intent);
        overridePendingTransition(0, 0);
    }

    @Override
    public void onBackPressed() {
        finish();
        overridePendingTransition(0, 0);
    }

    private class ChannelAdapter extends RecyclerView.Adapter<ChannelAdapter.Holder> {
        class Holder extends RecyclerView.ViewHolder {
            TextView title;
            TextView sub;
            Holder(View view) {
                super(view);
                title = view.findViewById(1);
                sub = view.findViewById(2);
            }
        }

        @Override public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            LinearLayout row = new LinearLayout(BeeGuideActivity.this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setFocusable(true);
            row.setPadding(dp(16), dp(12), dp(16), dp(12));
            row.setBackground(rounded(Color.TRANSPARENT, 10, Color.TRANSPARENT, 0));
            TextView title = text("", BeeTheme.text(BeeGuideActivity.this), 16, true);
            title.setId(1);
            title.setMaxLines(1);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(title);
            TextView sub = text("", BeeTheme.muted(BeeGuideActivity.this), 12, false);
            sub.setId(2);
            sub.setMaxLines(1);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            sub.setPadding(0, dp(3), 0, 0);
            row.addView(sub);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(3), 0, dp(3));
            row.setLayoutParams(lp);
            return new Holder(row);
        }

        @Override public void onBindViewHolder(Holder holder, int position) {
            BeeNativeStore.Item channel = filtered.get(position);
            holder.title.setText(channel.name);
            String nowProgram = null;
            if (snapshot != null && channel.tvgId != null) {
                List<String[]> programs = snapshot.epg.get(channel.tvgId);
                long now = System.currentTimeMillis();
                if (programs != null) {
                    // Mesmo criterio do painel (dedupePrograms): entre
                    // programas sobrepostos vale o que comecou por ultimo.
                    String[] current = null;
                    for (String[] program : programs) {
                        try {
                            long start = Long.parseLong(program[1]);
                            long stop = Long.parseLong(program[2]);
                            if (start <= now && now < stop && (current == null
                                    || start > Long.parseLong(current[1]))) {
                                current = program;
                            }
                        } catch (Exception ignored) {}
                    }
                    if (current != null) nowProgram = "Agora: " + current[0];
                }
            }
            holder.sub.setText(nowProgram != null ? nowProgram : channel.category);
            holder.itemView.setOnClickListener(v -> play(channel));
            holder.itemView.setOnFocusChangeListener((v, hasFocus) -> {
                v.setBackground(hasFocus ? accentGradient(12)
                    : rounded(Color.TRANSPARENT, 10, Color.TRANSPARENT, 0));
                holder.title.setTextColor(hasFocus ? (BeeTheme.isLight(BeeGuideActivity.this) ? Color.WHITE : Color.BLACK) : BeeTheme.text(BeeGuideActivity.this));
                holder.sub.setTextColor(hasFocus
                    ? (BeeTheme.isLight(BeeGuideActivity.this)
                        ? Color.parseColor("#D9D9D9") : Color.parseColor("#333333"))
                    : BeeTheme.muted(BeeGuideActivity.this));
                if (hasFocus) schedulePrograms(channel);
            });
        }

        @Override public int getItemCount() {
            return filtered.size();
        }
    }
}
