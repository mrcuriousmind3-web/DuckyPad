using System.ComponentModel;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.Runtime.InteropServices;
using System.Windows.Forms;

namespace DuckyPad;

internal static class GfxHelpers
{
    private const int DwmwaUseImmersiveDarkMode = 20;
    private const int DwmwaWindowCornerPreference = 33;
    private const int DwmwaBorderColor = 34;
    private const int DwmwcpRound = 2;

    [DllImport("dwmapi.dll")]
    private static extern int DwmSetWindowAttribute(IntPtr hwnd, int attr, ref int attrValue, int attrSize);

    public static void ApplyModernWindowChrome(Form form, int cornerRadius = 24)
    {
        if (!form.IsHandleCreated) return;

        try
        {
            var dark = 1;
            _ = DwmSetWindowAttribute(form.Handle, DwmwaUseImmersiveDarkMode, ref dark, sizeof(int));

            if (Environment.OSVersion.Version.Build >= 22000)
            {
                var corner = DwmwcpRound;
                _ = DwmSetWindowAttribute(form.Handle, DwmwaWindowCornerPreference, ref corner, sizeof(int));

                // COLORREF is 0x00BBGGRR
                var border = 0x00583825;
                _ = DwmSetWindowAttribute(form.Handle, DwmwaBorderColor, ref border, sizeof(int));
                form.Region = null;
                return;
            }
        }
        catch
        {
            // Fall back to rounded Region on older Windows builds.
        }

        using var path = CreateRoundedRect(new RectangleF(0, 0, form.Width, form.Height), cornerRadius);
        form.Region?.Dispose();
        form.Region = new Region(path);
    }

    public static GraphicsPath CreateRoundedRect(RectangleF rect, float radius)
    {
        var path = new GraphicsPath();
        if (rect.Width <= 0 || rect.Height <= 0)
            return path;

        var r = Math.Min(radius, Math.Min(rect.Width, rect.Height) / 2f);
        if (r <= 0.5f)
        {
            path.AddRectangle(rect);
            return path;
        }

        var d = r * 2f;
        path.AddArc(rect.X, rect.Y, d, d, 180, 90);
        path.AddArc(rect.Right - d, rect.Y, d, d, 270, 90);
        path.AddArc(rect.Right - d, rect.Bottom - d, d, d, 0, 90);
        path.AddArc(rect.X, rect.Bottom - d, d, d, 90, 90);
        path.CloseFigure();
        return path;
    }

    public static void FillRoundedRect(Graphics g, Brush brush, RectangleF rect, float radius)
    {
        using var path = CreateRoundedRect(rect, radius);
        g.FillPath(brush, path);
    }

    public static void DrawRoundedRect(Graphics g, Pen pen, RectangleF rect, float radius)
    {
        using var path = CreateRoundedRect(rect, radius);
        g.DrawPath(pen, path);
    }
}

internal sealed class DuckMascotBadge : Control
{
    private float _phase;
    private bool _connected;

    public DuckMascotBadge()
    {
        SetStyle(
            ControlStyles.SupportsTransparentBackColor |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.UserPaint,
            true);
        BackColor = Color.Transparent;
        Size = new Size(76, 76);
    }

    public void UpdateAnimation(float phase, bool connected)
    {
        _phase = phase;
        _connected = connected;
        Invalidate();
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;

        var floatY = MathF.Sin(_phase) * 3.0f;
        var auraColor = _connected
            ? Color.FromArgb(62, 68, 230, 174)
            : Color.FromArgb(56, 255, 210, 82);

        // Ambient anti-gravity aura
        using (var auraPath = new GraphicsPath())
        {
            auraPath.AddEllipse(4, 4, Width - 8, Height - 8);
            using var pgb = new PathGradientBrush(auraPath)
            {
                CenterColor = auraColor,
                SurroundColors = new[] { Color.Transparent }
            };
            g.FillEllipse(pgb, 4, 4, Width - 8, Height - 8);
        }

        // Ground shadow that shrinks slightly as duck floats up
        var shadowScale = 1f - (floatY * 0.03f);
        var shadowW = 36f * shadowScale;
        using (var shadowBrush = new SolidBrush(Color.FromArgb(90, 4, 8, 18)))
        {
            g.FillEllipse(shadowBrush, (Width - shadowW) / 2f, Height - 11f, shadowW, 6f);
        }

        // Floating rounded squircle medallion
        var cardRect = new RectangleF(10f, 8f + floatY, Width - 20f, Height - 22f);
        using (var cardBrush = new LinearGradientBrush(
            cardRect,
            Color.FromArgb(245, 28, 42, 72),
            Color.FromArgb(245, 14, 22, 40),
            LinearGradientMode.Vertical))
        {
            GfxHelpers.FillRoundedRect(g, cardBrush, cardRect, 18f);
        }

        using (var rimPen = new Pen(
            _connected ? Color.FromArgb(165, 94, 234, 182) : Color.FromArgb(145, 255, 214, 92),
            1.4f))
        {
            GfxHelpers.DrawRoundedRect(g, rimPen, cardRect, 18f);
        }

        var cx = Width / 2f;
        var cy = Height / 2f - 1f + floatY;

        // Cyber headset band
        using (var bandPen = new Pen(Color.FromArgb(92, 200, 255), 3.2f)
        {
            StartCap = LineCap.Round,
            EndCap = LineCap.Round
        })
        {
            g.DrawArc(bandPen, cx - 16f, cy - 17f, 32f, 28f, 195, 150);
        }

        // Duck head
        var headRect = new RectangleF(cx - 12f, cy - 11f, 24f, 22f);
        using (var headBrush = new LinearGradientBrush(
            headRect,
            Color.FromArgb(255, 232, 118),
            Color.FromArgb(245, 182, 48),
            LinearGradientMode.Vertical))
        {
            g.FillEllipse(headBrush, headRect);
        }

        // Specular highlight on head
        using (var shineBrush = new SolidBrush(Color.FromArgb(90, 255, 255, 255)))
        {
            g.FillEllipse(shineBrush, cx - 7f, cy - 9f, 9f, 4.5f);
        }

        // Headset earcup
        using (var cupBrush = new SolidBrush(Color.FromArgb(30, 44, 72)))
        using (var cupPen = new Pen(Color.FromArgb(92, 200, 255), 1.6f))
        {
            var cupRect = new RectangleF(cx - 15.5f, cy - 4f, 7f, 11f);
            GfxHelpers.FillRoundedRect(g, cupBrush, cupRect, 3.5f);
            GfxHelpers.DrawRoundedRect(g, cupPen, cupRect, 3.5f);
        }

        // Cute beak
        var beakRect = new RectangleF(cx + 5f, cy - 1.5f, 11f, 7.5f);
        using (var beakBrush = new LinearGradientBrush(
            beakRect,
            Color.FromArgb(255, 154, 62),
            Color.FromArgb(232, 102, 34),
            LinearGradientMode.Vertical))
        {
            GfxHelpers.FillRoundedRect(g, beakBrush, beakRect, 3.5f);
        }

        // Eye + glint
        using (var eyeBrush = new SolidBrush(Color.FromArgb(18, 24, 38)))
        using (var glintBrush = new SolidBrush(Color.White))
        {
            g.FillEllipse(eyeBrush, cx + 1.5f, cy - 5.5f, 4.5f, 4.8f);
            g.FillEllipse(glintBrush, cx + 3.2f, cy - 4.7f, 1.6f, 1.6f);
        }
    }
}

internal sealed class GlassCardPanel : Panel
{
    [DesignerSerializationVisibility(DesignerSerializationVisibility.Hidden)]
    public float CornerRadius { get; set; } = 20f;
    [DesignerSerializationVisibility(DesignerSerializationVisibility.Hidden)]
    public Color TopColor { get; set; } = Color.FromArgb(215, 24, 35, 58);
    [DesignerSerializationVisibility(DesignerSerializationVisibility.Hidden)]
    public Color BottomColor { get; set; } = Color.FromArgb(225, 16, 24, 42);
    [DesignerSerializationVisibility(DesignerSerializationVisibility.Hidden)]
    public Color BorderColor { get; set; } = Color.FromArgb(72, 118, 152, 214);
    [DesignerSerializationVisibility(DesignerSerializationVisibility.Hidden)]
    public Color HighlightColor { get; set; } = Color.FromArgb(55, 255, 255, 255);

    public GlassCardPanel()
    {
        SetStyle(
            ControlStyles.SupportsTransparentBackColor |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true);
        BackColor = Color.Transparent;
    }

    protected override void OnPaintBackground(PaintEventArgs e)
    {
        base.OnPaintBackground(e);
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;

        var shadowRect = new RectangleF(2, 4, Width - 4, Height - 5);
        using (var shadowBrush = new SolidBrush(Color.FromArgb(65, 3, 6, 14)))
        {
            GfxHelpers.FillRoundedRect(g, shadowBrush, shadowRect, CornerRadius + 1f);
        }

        var cardRect = new RectangleF(1, 1, Width - 3, Height - 5);
        using (var bgBrush = new LinearGradientBrush(cardRect, TopColor, BottomColor, LinearGradientMode.Vertical))
        {
            GfxHelpers.FillRoundedRect(g, bgBrush, cardRect, CornerRadius);
        }

        // Top glass rim highlight
        using (var topPen = new Pen(HighlightColor, 1.2f))
        {
            g.DrawArc(topPen, cardRect.X + 1, cardRect.Y + 1, CornerRadius * 2f, CornerRadius * 2f, 180, 90);
            g.DrawLine(topPen, cardRect.X + CornerRadius, cardRect.Y + 1, cardRect.Right - CornerRadius, cardRect.Y + 1);
            g.DrawArc(topPen, cardRect.Right - CornerRadius * 2f - 1, cardRect.Y + 1, CornerRadius * 2f, CornerRadius * 2f, 270, 90);
        }

        using var borderPen = new Pen(BorderColor, 1.2f);
        GfxHelpers.DrawRoundedRect(g, borderPen, cardRect, CornerRadius);
    }
}

internal enum PillButtonStyle
{
    Secondary,
    Primary,
    Success,
    Danger,
    Ghost
}

internal sealed class PillButton : Control
{
    private bool _hovered;
    private bool _pressed;
    private PillButtonStyle _style = PillButtonStyle.Secondary;
    private float _cornerRadius = 15f;

    public PillButton()
    {
        SetStyle(
            ControlStyles.SupportsTransparentBackColor |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true);
        BackColor = Color.Transparent;
        ForeColor = Color.FromArgb(238, 244, 255);
        Font = new Font("Segoe UI Semibold", 9.2F, FontStyle.Bold);
        Cursor = Cursors.Hand;
        Size = new Size(140, 38);
    }

    [DesignerSerializationVisibility(DesignerSerializationVisibility.Hidden)]
    public PillButtonStyle Style
    {
        get => _style;
        set { _style = value; Invalidate(); }
    }

    [DesignerSerializationVisibility(DesignerSerializationVisibility.Hidden)]
    public float CornerRadius
    {
        get => _cornerRadius;
        set { _cornerRadius = value; Invalidate(); }
    }

    protected override void OnMouseEnter(EventArgs e)
    {
        _hovered = true;
        Invalidate();
        base.OnMouseEnter(e);
    }

    protected override void OnMouseLeave(EventArgs e)
    {
        _hovered = false;
        _pressed = false;
        Invalidate();
        base.OnMouseLeave(e);
    }

    protected override void OnMouseDown(MouseEventArgs e)
    {
        if (e.Button == MouseButtons.Left && Enabled)
        {
            _pressed = true;
            Invalidate();
        }
        base.OnMouseDown(e);
    }

    protected override void OnMouseUp(MouseEventArgs e)
    {
        _pressed = false;
        Invalidate();
        base.OnMouseUp(e);
    }

    protected override void OnKeyDown(KeyEventArgs e)
    {
        if (Enabled && (e.KeyCode == Keys.Space || e.KeyCode == Keys.Enter))
        {
            OnClick(EventArgs.Empty);
            e.Handled = true;
        }
        base.OnKeyDown(e);
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;

        var yOffset = _pressed ? 1f : 0f;
        var rect = new RectangleF(1f, 1f + yOffset, Width - 3f, Height - 3f);

        (Color top, Color bottom, Color border, Color ink) = ResolvePalette();

        if (!Enabled)
        {
            top = Color.FromArgb(140, 26, 36, 56);
            bottom = Color.FromArgb(140, 20, 28, 46);
            border = Color.FromArgb(55, 110, 134, 175);
            ink = Color.FromArgb(130, 152, 186);
        }

        if (Enabled && _hovered && _style == PillButtonStyle.Primary)
        {
            using var glow = new SolidBrush(Color.FromArgb(38, 255, 214, 83));
            GfxHelpers.FillRoundedRect(g, glow, new RectangleF(0, 0, Width - 1, Height - 1), _cornerRadius + 2f);
        }

        using (var bg = new LinearGradientBrush(rect, top, bottom, LinearGradientMode.Vertical))
        {
            GfxHelpers.FillRoundedRect(g, bg, rect, _cornerRadius);
        }

        using (var borderPen = new Pen(border, 1.2f))
        {
            GfxHelpers.DrawRoundedRect(g, borderPen, rect, _cornerRadius);
        }

        using var inkBrush = new SolidBrush(ink);
        var sf = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
        g.DrawString(Text, Font, inkBrush, rect, sf);
    }

    private (Color top, Color bottom, Color border, Color ink) ResolvePalette()
    {
        return _style switch
        {
            PillButtonStyle.Primary => _hovered
                ? (Color.FromArgb(255, 229, 128), Color.FromArgb(245, 192, 56), Color.FromArgb(255, 240, 170), Color.FromArgb(20, 26, 38))
                : (Color.FromArgb(255, 218, 96), Color.FromArgb(238, 178, 42), Color.FromArgb(255, 232, 146), Color.FromArgb(20, 26, 38)),
            PillButtonStyle.Success => _hovered
                ? (Color.FromArgb(54, 156, 116), Color.FromArgb(34, 114, 84), Color.FromArgb(114, 230, 164), Color.FromArgb(236, 255, 244))
                : (Color.FromArgb(40, 128, 96), Color.FromArgb(26, 94, 70), Color.FromArgb(90, 206, 144), Color.FromArgb(224, 252, 236)),
            PillButtonStyle.Danger => _hovered
                ? (Color.FromArgb(206, 68, 86), Color.FromArgb(164, 42, 60), Color.FromArgb(255, 132, 148), Color.White)
                : (Color.FromArgb(46, 34, 52), Color.FromArgb(34, 24, 40), Color.FromArgb(110, 72, 92), Color.FromArgb(242, 214, 222)),
            PillButtonStyle.Ghost => _hovered
                ? (Color.FromArgb(190, 46, 64, 98), Color.FromArgb(190, 34, 48, 76), Color.FromArgb(110, 132, 168, 226), Color.White)
                : (Color.FromArgb(130, 28, 40, 66), Color.FromArgb(130, 22, 32, 54), Color.FromArgb(65, 108, 140, 198), Color.FromArgb(216, 226, 245)),
            _ => _hovered
                ? (Color.FromArgb(54, 72, 110), Color.FromArgb(38, 52, 82), Color.FromArgb(128, 156, 212), Color.White)
                : (Color.FromArgb(40, 54, 86), Color.FromArgb(28, 39, 64), Color.FromArgb(84, 112, 162), Color.FromArgb(234, 240, 255))
        };
    }
}

internal sealed class ModernToggleSwitch : Control
{
    private bool _checked = true;
    private bool _hovered;

    public event EventHandler? CheckedChanged;

    public ModernToggleSwitch()
    {
        SetStyle(
            ControlStyles.SupportsTransparentBackColor |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.UserPaint,
            true);
        BackColor = Color.Transparent;
        ForeColor = Color.FromArgb(204, 216, 238);
        Font = new Font("Segoe UI", 9.5F);
        Cursor = Cursors.Hand;
        Size = new Size(245, 28);
    }

    [DesignerSerializationVisibility(DesignerSerializationVisibility.Hidden)]
    public bool Checked
    {
        get => _checked;
        set
        {
            if (_checked == value) return;
            _checked = value;
            Invalidate();
            CheckedChanged?.Invoke(this, EventArgs.Empty);
        }
    }

    protected override void OnClick(EventArgs e)
    {
        Checked = !Checked;
        base.OnClick(e);
    }

    protected override void OnMouseEnter(EventArgs e)
    {
        _hovered = true;
        Invalidate();
        base.OnMouseEnter(e);
    }

    protected override void OnMouseLeave(EventArgs e)
    {
        _hovered = false;
        Invalidate();
        base.OnMouseLeave(e);
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;

        var trackRect = new RectangleF(1f, (Height - 22f) / 2f, 42f, 22f);
        var trackColor = _checked
            ? (_hovered ? Color.FromArgb(100, 236, 178) : Color.FromArgb(74, 210, 148))
            : (_hovered ? Color.FromArgb(58, 76, 110) : Color.FromArgb(42, 56, 84));
        var borderColor = _checked
            ? Color.FromArgb(136, 246, 198)
            : Color.FromArgb(84, 108, 150);

        using (var trackBrush = new SolidBrush(trackColor))
        using (var borderPen = new Pen(borderColor, 1.2f))
        {
            GfxHelpers.FillRoundedRect(g, trackBrush, trackRect, 11f);
            GfxHelpers.DrawRoundedRect(g, borderPen, trackRect, 11f);
        }

        var knobX = _checked ? trackRect.Right - 19f : trackRect.X + 3f;
        var knobY = trackRect.Y + 3f;
        using (var knobBrush = new SolidBrush(Color.White))
        {
            g.FillEllipse(knobBrush, knobX, knobY, 16f, 16f);
        }

        using var textBrush = new SolidBrush(ForeColor);
        var sf = new StringFormat { Alignment = StringAlignment.Near, LineAlignment = StringAlignment.Center };
        g.DrawString(Text, Font, textBrush, new RectangleF(52f, 0f, Width - 54f, Height), sf);
    }
}

internal sealed class StatusPillBadge : Control
{
    private Color _accentColor = Color.FromArgb(255, 214, 83);
    private float _pulsePhase;

    public StatusPillBadge()
    {
        SetStyle(
            ControlStyles.SupportsTransparentBackColor |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true);
        BackColor = Color.Transparent;
        Font = new Font("Segoe UI Semibold", 9.5F, FontStyle.Bold);
        Size = new Size(340, 32);
    }

    [DesignerSerializationVisibility(DesignerSerializationVisibility.Hidden)]
    public Color AccentColor
    {
        get => _accentColor;
        set { _accentColor = value; Invalidate(); }
    }

    public void SetPulse(float phase)
    {
        _pulsePhase = phase;
        Invalidate();
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;

        var rect = new RectangleF(1f, 1f, Width - 3f, Height - 3f);
        var radius = rect.Height / 2f;

        using (var bg = new SolidBrush(Color.FromArgb(34, _accentColor)))
        using (var border = new Pen(Color.FromArgb(120, _accentColor), 1.2f))
        {
            GfxHelpers.FillRoundedRect(g, bg, rect, radius);
            GfxHelpers.DrawRoundedRect(g, border, rect, radius);
        }

        var pulse = 0.55f + 0.45f * MathF.Sin(_pulsePhase);
        var dotCx = 16f;
        var dotCy = Height / 2f;
        using (var halo = new SolidBrush(Color.FromArgb((int)(85 * pulse), _accentColor)))
        using (var dot = new SolidBrush(_accentColor))
        {
            g.FillEllipse(halo, dotCx - 7f, dotCy - 7f, 14f, 14f);
            g.FillEllipse(dot, dotCx - 4f, dotCy - 4f, 8f, 8f);
        }

        using var textBrush = new SolidBrush(Color.FromArgb(240, 245, 255));
        var sf = new StringFormat
        {
            Alignment = StringAlignment.Near,
            LineAlignment = StringAlignment.Center,
            Trimming = StringTrimming.EllipsisCharacter
        };
        g.DrawString(Text, Font, textBrush, new RectangleF(29f, 0f, Width - 38f, Height), sf);
    }
}

internal sealed class PinDisplayPill : Control
{
    private bool _hovered;
    private bool _copiedRecently;

    public PinDisplayPill()
    {
        SetStyle(
            ControlStyles.SupportsTransparentBackColor |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.UserPaint,
            true);
        BackColor = Color.Transparent;
        Font = new Font("Consolas", 21F, FontStyle.Bold);
        Cursor = Cursors.Hand;
        Size = new Size(204, 48);
    }

    public void FlashCopied(bool copied)
    {
        _copiedRecently = copied;
        Invalidate();
    }

    protected override void OnMouseEnter(EventArgs e)
    {
        _hovered = true;
        Invalidate();
        base.OnMouseEnter(e);
    }

    protected override void OnMouseLeave(EventArgs e)
    {
        _hovered = false;
        Invalidate();
        base.OnMouseLeave(e);
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;

        var rect = new RectangleF(1f, 1f, Width - 3f, Height - 3f);
        var accent = _copiedRecently ? Color.FromArgb(114, 230, 164) : Color.FromArgb(255, 214, 83);

        using (var bg = new LinearGradientBrush(
            rect,
            Color.FromArgb(245, 13, 20, 36),
            Color.FromArgb(245, 9, 14, 26),
            LinearGradientMode.Vertical))
        {
            GfxHelpers.FillRoundedRect(g, bg, rect, 16f);
        }

        using (var border = new Pen(Color.FromArgb(_hovered ? 210 : 130, accent), 1.4f))
        {
            GfxHelpers.DrawRoundedRect(g, border, rect, 16f);
        }

        var display = Text.Length == 6 ? $"{Text[..3]} {Text[3..]}" : Text;
        if (_copiedRecently) display = "COPIED";

        using var ink = new SolidBrush(accent);
        var sf = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
        g.DrawString(display, Font, ink, rect, sf);
    }
}

internal sealed class PillSegmentSelector : Control
{
    private readonly string[] _items;
    private int _selectedIndex;

    public event EventHandler? SelectedIndexChanged;

    public PillSegmentSelector(params string[] items)
    {
        _items = items;
        SetStyle(
            ControlStyles.SupportsTransparentBackColor |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true);
        BackColor = Color.Transparent;
        Font = new Font("Segoe UI Semibold", 8.5F, FontStyle.Bold);
        Cursor = Cursors.Hand;
        Size = new Size(216, 30);
    }

    [DesignerSerializationVisibility(DesignerSerializationVisibility.Hidden)]
    public int SelectedIndex
    {
        get => _selectedIndex;
        set
        {
            var clamped = Math.Clamp(value, 0, Math.Max(0, _items.Length - 1));
            if (_selectedIndex == clamped) return;
            _selectedIndex = clamped;
            Invalidate();
            SelectedIndexChanged?.Invoke(this, EventArgs.Empty);
        }
    }

    protected override void OnMouseDown(MouseEventArgs e)
    {
        if (_items.Length > 0 && e.Button == MouseButtons.Left)
        {
            var idx = (int)(e.X / (Width / (float)_items.Length));
            SelectedIndex = Math.Clamp(idx, 0, _items.Length - 1);
        }
        base.OnMouseDown(e);
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;

        var outer = new RectangleF(1f, 1f, Width - 3f, Height - 3f);
        using (var bg = new SolidBrush(Color.FromArgb(210, 14, 21, 36)))
        using (var border = new Pen(Color.FromArgb(75, 112, 148, 206), 1.1f))
        {
            GfxHelpers.FillRoundedRect(g, bg, outer, outer.Height / 2f);
            GfxHelpers.DrawRoundedRect(g, border, outer, outer.Height / 2f);
        }

        if (_items.Length == 0) return;
        var segW = (outer.Width - 6f) / _items.Length;
        var sf = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };

        for (var i = 0; i < _items.Length; i++)
        {
            var segRect = new RectangleF(outer.X + 3f + i * segW, outer.Y + 3f, segW, outer.Height - 6f);
            var active = i == _selectedIndex;
            if (active)
            {
                using var activeBg = new LinearGradientBrush(
                    segRect,
                    Color.FromArgb(255, 218, 96),
                    Color.FromArgb(238, 178, 42),
                    LinearGradientMode.Vertical);
                GfxHelpers.FillRoundedRect(g, activeBg, segRect, segRect.Height / 2f);
            }

            using var ink = new SolidBrush(active ? Color.FromArgb(20, 26, 38) : Color.FromArgb(186, 202, 228));
            g.DrawString(_items[i], Font, ink, segRect, sf);
        }
    }
}
