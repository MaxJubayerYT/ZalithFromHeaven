package net.kdt.pojavlaunch.fragments;

import android.annotation.SuppressLint;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.movtery.zalithlauncher.R;
import com.movtery.zalithlauncher.databinding.FragmentElybyLoginBinding;
import com.movtery.zalithlauncher.event.value.ElyByLoginEvent;
import com.movtery.zalithlauncher.feature.accounts.elyby.ElyByAuth;
import com.movtery.zalithlauncher.feature.log.Logging;
import com.movtery.zalithlauncher.ui.fragment.BaseFragment;

import org.greenrobot.eventbus.EventBus;

/**
 * Ely.by OAuth2 login page. Mirrors MicrosoftLoginFragment: loads the
 * authorize URL in a WebView and captures the internalredirect://complete
 * redirect carrying the authorization code.
 */
public class ElyByLoginFragment extends BaseFragment {
    public static final String TAG = "ELYBY_LOGIN_FRAGMENT";
    private FragmentElybyLoginBinding binding;
    private boolean mBlankClient = true;

    public ElyByLoginFragment() {
        super(R.layout.fragment_elyby_login);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentElybyLoginBinding.inflate(getLayoutInflater());
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        binding.returnButton.setOnClickListener(v -> forceBack());

        setWebViewSettings();
        if (savedInstanceState == null) startNewSession();
        else restoreWebViewState(savedInstanceState);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setWebViewSettings() {
        WebSettings settings = binding.webView.getSettings();
        settings.setJavaScriptEnabled(true);
        binding.webView.setWebViewClient(new WebViewTrackClient());
        mBlankClient = false;
    }

    private void startNewSession() {
        CookieManager.getInstance().removeAllCookies((b) -> {
            binding.webView.clearHistory();
            binding.webView.clearCache(true);
            binding.webView.clearFormData();
            binding.webView.clearHistory();
            binding.webView.loadUrl(ElyByAuth.AUTHORIZE_URL);
        });
    }

    private void restoreWebViewState(Bundle savedInstanceState) {
        Logging.i("ElyByLoginFragment", "Restoring state...");
        if (binding.webView.restoreState(savedInstanceState) == null) {
            Logging.w("ElyByLoginFragment", "Failed to restore state, starting afresh");
            startNewSession();
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        if (mBlankClient) binding.webView.setWebViewClient(new WebViewTrackClient());
    }

    @Override
    public boolean onBackPressed() {
        if (canGoBack()) {
            goBack();
            return false;
        }
        return super.onBackPressed();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        binding.webView.setWebViewClient(new WebViewClient());
        mBlankClient = true;
        super.onSaveInstanceState(outState);
        binding.webView.saveState(outState);
    }

    public boolean canGoBack() {
        return binding.webView.canGoBack();
    }

    public void goBack() {
        binding.webView.goBack();
    }

    class WebViewTrackClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            if (url.startsWith(ElyByAuth.REDIRECT_URI)) {
                Uri uri = Uri.parse(url);
                String error = uri.getQueryParameter("error");
                if ("access_denied".equals(error) || uri.getQueryParameter("code") == null) {
                    // User cancelled/denied the authorization: just leave.
                    forceBack();
                    return true;
                }
                EventBus.getDefault().post(new ElyByLoginEvent(uri));
                Toast.makeText(view.getContext(), getString(R.string.account_login_start), Toast.LENGTH_SHORT).show();
                forceBack();
                return true;
            }

            return super.shouldOverrideUrlLoading(view, url);
        }
    }
}
